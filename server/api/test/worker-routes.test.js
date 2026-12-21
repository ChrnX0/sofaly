// Roda com: cd server/api && node --test
// O Worker de ponta a ponta (src/index.js, a rota de verdade): o que os testes de quota.test.js e pairing.test.js provam por
// peça, aqui é provado pela porta da frente, com pedido assinado de verdade. Contadores e caixas são de mentira (Map),
// o Pairing é a classe real. Prova: pedido assinado repetido volta 409; leitura da caixa vale uma vez; o 21º pareamento
// do mesmo aparelho volta 429; o código é de uso único; envelope grande demais NÃO gasta o código.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { register } from 'node:module';
import { signedText, idFromKey, LIMITS } from '../src/rules.js';

const fake = 'data:text/javascript,' + encodeURIComponent(
  'export class DurableObject { constructor(ctx, env) { this.ctx = ctx; this.env = env; } }');
register('data:text/javascript,' + encodeURIComponent(
  `export async function resolve(s, c, next) { return s === 'cloudflare:workers' ? { url: ${JSON.stringify(fake)}, shortCircuit: true } : next(s, c); }`));
const { default: worker } = await import('../src/index.js');
const { Pairing } = await import('../src/pairing.js');

const b64u = (bytes) => Buffer.from(bytes).toString('base64url');

async function aparelho() {
  const par = await crypto.subtle.generateKey({ name: 'Ed25519' }, true, ['sign', 'verify']);
  const publica = new Uint8Array(await crypto.subtle.exportKey('raw', par.publicKey));
  const id = await idFromKey(publica);
  // Assina com o relógio de agora; `body` entra na assinatura, então mudar o corpo muda a assinatura.
  async function pedir(env, method, path, body = new Uint8Array(0), ip = '1.2.3.4', query = '') {
    const time = Math.floor(Date.now() / 1000);
    const texto = await signedText(method, path, time, body);
    const sig = new Uint8Array(await crypto.subtle.sign({ name: 'Ed25519' }, par.privateKey, texto));
    const headers = { 'x-sofaly-key': b64u(publica), 'x-sofaly-time': String(time), 'x-sofaly-signature': b64u(sig), 'cf-connecting-ip': ip };
    const req = new Request('https://api.sofaly.tv' + path + query, { method, headers, body: method === 'GET' ? undefined : body });
    return worker.fetch(req, env, {});
  }
  return { id, pedir };
}

function memoriaDoDO() {
  const m = new Map(); let alarme = null;
  return { storage: {
    get: async (k) => (Array.isArray(k) ? new Map(k.map((x) => [x, m.get(x)])) : m.get(k)),
    put: async (o) => { for (const [k, v] of Object.entries(o)) m.set(k, v); },
    deleteAll: async () => { m.clear(); alarme = null; },
    setAlarm: async (t) => { alarme = t; },
  } };
}

function ambiente() {
  const contadores = new Map(); const vistas = new Map(); const pares = new Map(); const caixas = new Map();
  const entregas = []; const registro = { usosDeCodigo: 0, paginas: [] };
  const caixa = (nome) => caixas.get(nome) ?? caixas.set(nome, {
    claim: async () => ({}), allow: async () => ({}), pending: async () => [], page: async (limit) => { registro.paginas.push(limit); return { envelopes: [], more: limit > 0 }; }, ack: async () => ({}),
    deliver: async (de, buf) => { entregas.push({ de, nome, n: buf.byteLength }); return {}; },
  }).get(nome);
  return {
    entregas, registro,
    QUOTA: { idFromName: (k) => k, get: (k) => ({
      take: async (bucket, limit, day) => { const c = `${k}|${bucket}|${day}`; const n = contadores.get(c) ?? 0; if (n >= limit) return false; contadores.set(c, n + 1); return true; },
      once: async (h, ate, agora) => { const c = `${k}|${h}`; if ((vistas.get(c) ?? -1) >= agora) return false; vistas.set(c, ate); return true; },
    }) },
    MAILBOX: { idFromName: (k) => k, get: (k) => caixa(k) },
    PAIRING: { idFromName: (k) => k, get: (k) => {
      if (!pares.has(k)) pares.set(k, new Pairing({ storage: memoriaDoDO().storage }, {}));
      const p = pares.get(k);
      return { open: (tv) => p.open(tv), use: () => { registro.usosDeCodigo++; return p.use(); } };
    } },
  };
}

const enc = (s) => new TextEncoder().encode(s);

test('o mesmo pedido assinado repetido volta 409, e um corpo diferente passa', async () => {
  const env = ambiente(); const tv = await aparelho();
  const corpo = enc('{"ids":[]}');
  // Dois pedidos idênticos dentro do mesmo segundo: assinatura igual (Ed25519 é determinística). Se o segundo mudar,
  // o teste ainda vale: repete até cair no mesmo segundo.
  let a, b;
  for (let i = 0; i < 5; i++) {
    const t0 = Math.floor(Date.now() / 1000);
    a = await tv.pedir(env, 'POST', '/v1/inbox/ack', corpo);
    b = await tv.pedir(env, 'POST', '/v1/inbox/ack', corpo);
    if (Math.floor(Date.now() / 1000) === t0) break;
    env.QUOTA = ambiente().QUOTA;
  }
  assert.equal(a.status, 200);
  assert.equal(b.status, 409);
  assert.deepEqual(await b.json(), { error: 'replayed request' });
  const c = await tv.pedir(env, 'POST', '/v1/inbox/ack', enc('{"ids":["x"]}'));
  assert.equal(c.status, 200, 'outro corpo = outra assinatura');
});

test('GET /v1/inbox/pending vale uma vez no mesmo segundo; sem assinatura volta 401', async () => {
  const env = ambiente(); const tv = await aparelho();
  let a, b;
  for (let i = 0; i < 5; i++) {
    const t0 = Math.floor(Date.now() / 1000);
    a = await tv.pedir(env, 'GET', '/v1/inbox/pending');
    b = await tv.pedir(env, 'GET', '/v1/inbox/pending');
    if (Math.floor(Date.now() / 1000) === t0) break;
    env.QUOTA = ambiente().QUOTA;
  }
  assert.equal(a.status, 200);
  assert.equal(b.status, 409);
  const sem = await worker.fetch(new Request('https://api.sofaly.tv/v1/inbox/pending'), env, {});
  assert.equal(sem.status, 401);
});

test('pareamento: o 21º pedido do mesmo aparelho volta 429 e outro aparelho não é afetado', async () => {
  const env = ambiente(); const tv = await aparelho(); const outro = await aparelho();
  for (let i = 0; i < 20; i++) {
    const r = await tv.pedir(env, 'POST', '/v1/pairing', enc(`n${i}`));
    assert.equal(r.status, 201, `pedido ${i + 1}`);
    assert.match((await r.json()).code, /^[A-Z2-9]{8}$/);
  }
  const estourou = await tv.pedir(env, 'POST', '/v1/pairing', enc('n20'));
  assert.equal(estourou.status, 429);
  assert.deepEqual(await estourou.json(), { error: 'daily limit' });
  const livre = await outro.pedir(env, 'POST', '/v1/pairing', enc('n0'), '5.6.7.8');
  assert.equal(livre.status, 201, 'outro aparelho, outra rede');
});

test('o código de pareamento é de uso único e entrega o envelope na caixa da TV', async () => {
  const env = ambiente(); const tv = await aparelho(); const celular = await aparelho();
  const { code } = await (await tv.pedir(env, 'POST', '/v1/pairing')).json();
  const ok = await celular.pedir(env, 'POST', `/v1/pairing/${code}`, enc('apresentacao'), '9.9.9.9');
  assert.equal(ok.status, 200);
  assert.deepEqual(await ok.json(), { tv: tv.id });
  assert.deepEqual(env.entregas.map((e) => [e.de, e.nome]), [[celular.id, tv.id]]);
  const segunda = await celular.pedir(env, 'POST', `/v1/pairing/${code}`, enc('apresentacao 2'), '9.9.9.9');
  assert.equal(segunda.status, 404, 'segunda vez: código já gasto');
  assert.equal(env.entregas.length, 1, 'nada foi entregue na segunda');
});

test('envelope grande demais volta 413 SEM gastar o código', async () => {
  const env = ambiente(); const tv = await aparelho(); const celular = await aparelho();
  const { code } = await (await tv.pedir(env, 'POST', '/v1/pairing')).json();
  const grande = new Uint8Array(LIMITS.envelopeBytes + 1);
  const r = await celular.pedir(env, 'POST', `/v1/pairing/${code}`, grande, '9.9.9.9');
  assert.equal(r.status, 413);
  assert.equal(env.registro.usosDeCodigo, 0, 'o Durable Object do código nem foi chamado');
  const bom = await celular.pedir(env, 'POST', `/v1/pairing/${code}`, enc('ok'), '9.9.9.9');
  assert.equal(bom.status, 200, 'o código ainda vale depois do 413');
});

test('rotas assinadas: o limite por rede responde 429 antes de qualquer conferência, e sem o binding nada muda', async () => {
  const env = ambiente(); const tv = await aparelho();
  const chaves = [];
  env.SIGNED_IP_LIMITER = { limit: async ({ key }) => { chaves.push(key); return { success: false }; } };
  const r = await tv.pedir(env, 'POST', '/v1/inbox/ack', enc('{"ids":[]}'), '2001:db8:1:2:aaaa:bbbb:cccc:dddd');
  assert.equal(r.status, 429);
  assert.deepEqual(chaves, ['2001:db8:1:2::/64'], 'IPv6 conta pela rede /64');
  // Sem assinatura nenhuma também volta 429 (o limite vem antes da conferência).
  const sem = await worker.fetch(new Request('https://api.sofaly.tv/v1/inbox/pending', { headers: { 'cf-connecting-ip': '9.9.9.9' } }), env, {});
  assert.equal(sem.status, 429);
  env.SIGNED_IP_LIMITER = { limit: async () => ({ success: true }) };
  assert.equal((await tv.pedir(env, 'POST', '/v1/inbox/ack', enc('{"ids":[]}'))).status, 200);
  delete env.SIGNED_IP_LIMITER;
  assert.equal((await tv.pedir(env, 'POST', '/v1/inbox/ack', enc('{"ids":["z"]}'))).status, 200);
});

test('GET /v1/inbox/pending?limit=N pagina (teto 50) e devolve more; sem limit é tudo, como antes', async () => {
  const env = ambiente(); const tv = await aparelho();
  const a = await tv.pedir(env, 'GET', '/v1/inbox/pending', new Uint8Array(0), '1.2.3.4', '?limit=25');
  assert.deepEqual(await a.json(), { envelopes: [], more: true });
  await new Promise((r) => setTimeout(r, 1100));   // a assinatura é por segundo
  await tv.pedir(env, 'GET', '/v1/inbox/pending', new Uint8Array(0), '1.2.3.4', '?limit=9999');
  await new Promise((r) => setTimeout(r, 1100));
  const velho = await tv.pedir(env, 'GET', '/v1/inbox/pending');
  assert.deepEqual(await velho.json(), { envelopes: [] });
  assert.deepEqual(env.registro.paginas, [25, 50, 0]);
});

test('toda resposta da API leva os cabeçalhos de segurança, e CORS não é aberto', async () => {
  const env = ambiente(); const tv = await aparelho();
  const rotas = [
    await worker.fetch(new Request('https://api.sofaly.tv/v1/health', { headers: { origin: 'https://evil.example' } }), env, {}),
    await worker.fetch(new Request('https://api.sofaly.tv/v1/plugins/recommended'), env, {}),
    await worker.fetch(new Request('https://api.sofaly.tv/v1/nao-existe'), env, {}),   // 401: sem assinatura
    await tv.pedir(env, 'GET', '/v1/inbox/pending'),
    await worker.fetch(new Request('https://api.sofaly.tv/v1/health', { method: 'OPTIONS', headers: { origin: 'https://evil.example', 'access-control-request-method': 'GET' } }), env, {}),
  ];
  for (const r of rotas) {
    assert.equal(r.headers.get('x-content-type-options'), 'nosniff');
    assert.match(r.headers.get('strict-transport-security'), /^max-age=\d{7,}$/);
    assert.ok(!/includeSubDomains/i.test(r.headers.get('strict-transport-security')));
    assert.equal(r.headers.get('content-security-policy'), "default-src 'none'; frame-ancestors 'none'");
    assert.equal(r.headers.get('x-frame-options'), 'DENY');
    assert.equal(r.headers.get('referrer-policy'), 'no-referrer');
    assert.equal(r.headers.get('access-control-allow-origin'), null);   // ninguém de fora lê a API pelo navegador
  }
  assert.equal(rotas[1].headers.get('cache-control'), 'public, max-age=3600');   // o que a rota pôs continua
});

test('withSecurityHeaders deixa passar a troca de protocolo do WebSocket e não sobrescreve cabeçalho da rota', async () => {
  const { withSecurityHeaders } = await import('../src/securityHeaders.js');
  const ws = { status: 101, webSocket: {}, headers: new Headers() };
  assert.equal(withSecurityHeaders(ws), ws);
  const r = withSecurityHeaders(new Response('x', { headers: { 'x-frame-options': 'SAMEORIGIN' } }));
  assert.equal(r.headers.get('x-frame-options'), 'SAMEORIGIN');
  assert.equal(r.headers.get('x-content-type-options'), 'nosniff');
});

test('GET público do desafio DNS respeita o limite por rede e não acorda a caixa quando passa do limite', async () => {
  const env = ambiente();
  let chamadas = 0;
  env.MAILBOX = { idFromName: (k) => k, get: () => ({ readTxt: async () => { chamadas++; return ['v']; } }) };
  env.SIGNED_IP_LIMITER = { limit: async () => ({ success: chamadas < 2 }) };
  const pedir = () => worker.fetch(new Request('https://api.sofaly.tv/v1/dns/txt/abcdefghijklmnopqrst', { headers: { 'cf-connecting-ip': '7.7.7.7' } }), env, {});
  assert.equal((await pedir()).status, 200);
  assert.equal((await pedir()).status, 200);
  const barrado = await pedir();
  assert.equal(barrado.status, 429);
  assert.deepEqual(await barrado.json(), { error: 'slow down' });
  assert.equal(chamadas, 2, 'o Durable Object não foi chamado no pedido barrado');
});

test('erro inesperado vira JSON 503 "try again" com os cabeçalhos de segurança, não exceção solta', async () => {
  const env = ambiente();
  env.MAILBOX = { idFromName: (k) => k, get: () => ({ readTxt: async () => { throw new Error('do estourou com id secreto'); } }) };
  const r = await worker.fetch(new Request('https://api.sofaly.tv/v1/dns/txt/abcdefghijklmnopqrst'), env, {});
  assert.equal(r.status, 503);
  assert.equal(r.headers.get('content-type'), 'application/json');
  assert.equal(r.headers.get('x-content-type-options'), 'nosniff');
  const texto = await r.text();
  assert.equal(texto, '{"error":"try again"}');
});

test('limites por rede usam o /64 no IPv6: trocar o fim do endereço não renova o limite', async () => {
  const { handleTranscribe } = await import('../src/transcribe.js');
  const chaves = [];
  const env = { AI: {}, TRANSCRIBE_IP_LIMITER: { limit: async ({ key }) => { chaves.push(key); return { success: true }; } } };
  const pedir = (ip) => handleTranscribe('transcribe', new Request('https://x/v1/transcribe', { method: 'POST', body: '!' }),
    new URL('https://x/v1/transcribe'), env, { ip });
  await pedir('2001:db8:1:2:aaaa:bbbb:cccc:1');
  await pedir('2001:db8:1:2:1111:2222:3333:4444');
  assert.equal(chaves[0], chaves[1]);
  assert.equal(chaves[0], 'ip:2001:db8:1:2::/64');
});

test('cofre: PUT assinado guarda, GET devolve, DELETE apaga; envelope estranho volta 400', async () => {
  const tv = await aparelho();
  const env = ambiente();
  let guardado = null;
  env.VAULT = { idFromName: (k) => k, get: () => ({
    put: async (t, now) => { guardado = t; return { bytes: t.length, at: now }; },
    get: async () => (guardado ? { data: guardado } : null),
    meta: async () => ({ exists: !!guardado }),
    wipe: async () => { guardado = null; },
  }) };
  const envelope = JSON.stringify({ tipo: 'tv-launcher-backup-cifrado', versao: 1, voltas: 1, sal: 'a', iv: 'b', dados: 'eA==' });
  const enc = (s) => new TextEncoder().encode(s);
  assert.equal((await tv.pedir(env, 'PUT', '/v1/vault', enc('{"tipo":"x"}'))).status, 400);
  assert.equal((await tv.pedir(env, 'PUT', '/v1/vault', enc(envelope))).status, 201);
  const got = await tv.pedir(env, 'GET', '/v1/vault');
  assert.equal(got.status, 200);
  assert.equal(await got.text(), envelope);
  assert.equal((await tv.pedir(env, 'DELETE', '/v1/vault')).status, 200);
  assert.equal((await tv.pedir(env, 'GET', '/v1/vault')).status, 404);
});

test('lembretes: PUT assinado planeja, GET mostra só contagem, DELETE apaga; plano estranho volta 400', async () => {
  const tv = await aparelho();
  const env = ambiente();
  let plano = null;
  env.REMINDERS = { idFromName: (k) => k, get: () => ({
    plan: async (endpoint, items) => { plano = { endpoint, items }; return { count: items.length, next: items[0]?.at ?? null }; },
    meta: async () => ({ count: plano ? plano.items.length : 0, next: null }),
    wipe: async () => { plano = null; },
  }) };
  const enc = (o) => new TextEncoder().encode(JSON.stringify(o));
  const item = { id: 'a1', at: Date.now() + 3_600_000, auth: 'vapid t=x.y.z, k=abc', body: 'AAAA' };
  assert.equal((await tv.pedir(env, 'PUT', '/v1/reminders', enc({ v: 1, endpoint: 'https://evil.example/x', items: [] }))).status, 400);
  assert.equal((await tv.pedir(env, 'PUT', '/v1/reminders', enc({ v: 1, endpoint: 'https://fcm.googleapis.com/fcm/send/abc', items: [item] }))).status, 201);
  assert.equal(plano.items.length, 1);
  const got = await tv.pedir(env, 'GET', '/v1/reminders');
  assert.equal((await got.json()).count, 1);
  env.REMINDERS_DISABLED = '1';
  assert.equal((await tv.pedir(env, 'PUT', '/v1/reminders', enc({ v: 1, endpoint: 'https://fcm.googleapis.com/x', items: [] }))).status, 503);
  // Desligado, apagar continua valendo (quem tira a TV do ar não fica com plano guardado).
  assert.equal((await tv.pedir(env, 'DELETE', '/v1/reminders')).status, 200);
  assert.equal(plano, null);
});
