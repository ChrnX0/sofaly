// Roda com: cd server/api && node --test
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { DAILY, NET_FACTOR, SIGNED_NET_FACTOR, keyName, keysFor, limitFor, identify, quotaFor, utcDayMs } from '../src/quota.js';
import { signedText, idFromKey } from '../src/rules.js';

const b64u = (bytes) => Buffer.from(bytes).toString('base64url');

async function pedidoAssinado(method, url, body = new Uint8Array(0), skew = 0) {
  const par = await crypto.subtle.generateKey({ name: 'Ed25519' }, true, ['sign', 'verify']);
  const publica = new Uint8Array(await crypto.subtle.exportKey('raw', par.publicKey));
  const time = Math.floor(Date.now() / 1000) + skew;
  const texto = await signedText(method, new URL(url).pathname, time, body);
  const sig = new Uint8Array(await crypto.subtle.sign({ name: 'Ed25519' }, par.privateKey, texto));
  const req = new Request(url, { method, headers: { 'x-sofaly-key': b64u(publica), 'x-sofaly-time': String(time), 'x-sofaly-signature': b64u(sig) } });
  return { req, id: await idFromKey(publica) };
}

// Durable Object de mentira: um contador por chave, com a mesma regra do quotaStore.js.
function envFalso() {
  const dados = new Map();
  return {
    dados,
    QUOTA: {
      idFromName: (k) => k,
      get: (k) => ({
        take: async (bucket, limit, day) => {
          const c = `${k}|${bucket}|${day}`;
          const n = dados.get(c) ?? 0;
          if (n >= limit) return false;
          dados.set(c, n + 1);
          return true;
        },
      }),
    },
  };
}

test('quem assinou paga no aparelho e na rede; sem assinatura, só na rede', () => {
  assert.deepEqual(keysFor('a'.repeat(20), '203.0.113.7'), [`id:${'a'.repeat(20)}`, 'net:203.0.113.7']);
  assert.deepEqual(keysFor(null, '203.0.113.7'), ['net:203.0.113.7']);
  // IPv6: a casa é a /64, trocar o fim do endereço não dá cota nova.
  assert.deepEqual(keysFor(null, '2001:db8:1:2::99'), keysFor(null, '2001:db8:1:2::1'));
});

test('a rede ganha mais que um aparelho (várias casas atrás do mesmo IP)', () => {
  assert.equal(limitFor('weather', 'id:x'), DAILY.weather);
  assert.equal(limitFor('weather', 'net:1.2.3.4'), DAILY.weather * NET_FACTOR);
  assert.equal(limitFor('desconhecido', 'id:x'), 0);
});

test('reconhece o aparelho pela assinatura, e ignora assinatura ruim', async () => {
  const { req, id } = await pedidoAssinado('GET', 'https://api.sofaly.tv/v1/weather?lat=1&lon=2');
  assert.equal(await identify(req), id);
  const { req: velho } = await pedidoAssinado('GET', 'https://api.sofaly.tv/v1/weather', undefined, -3600);
  assert.equal(await identify(velho), null, 'relógio muito fora');
  assert.equal(await identify(new Request('https://api.sofaly.tv/v1/weather')), null, 'sem assinatura');
  const corpo = new TextEncoder().encode('{"a":1}');
  const { req: post } = await pedidoAssinado('POST', 'https://api.sofaly.tv/v1/summary', corpo);
  assert.equal(await identify(post, new TextEncoder().encode('{"a":2}')), null, 'corpo trocado');
});

test('uma TV gasta a cota dela, não a das outras', async () => {
  const env = envFalso();
  const agora = () => Date.UTC(2026, 10, 26, 12);
  const a = quotaFor(env, 'a'.repeat(20), '198.51.100.1', agora);
  for (let i = 0; i < DAILY.summary; i++) assert.equal(await a('summary'), true);
  assert.equal(await a('summary'), false, 'a TV A passou do teto');
  const b = quotaFor(env, 'b'.repeat(20), '198.51.100.1', agora);
  assert.equal(await b('summary'), true, 'a TV B, mesma rede, continua');
  // Outro dia, cota nova.
  const amanha = quotaFor(env, 'a'.repeat(20), '198.51.100.1', () => agora() + 86_400_000);
  assert.equal(await amanha('summary'), true);
  assert.equal(utcDayMs(agora()) + 1, utcDayMs(agora() + 86_400_000));
});

test('criar ids novos não fura o teto da rede', async () => {
  const env = envFalso();
  const agora = () => Date.UTC(2026, 10, 26, 12);
  let ok = 0;
  for (let i = 0; i < DAILY.report * SIGNED_NET_FACTOR + 20; i++) {
    const id = String(i).padStart(20, 'a').slice(-20);
    if (await quotaFor(env, id, '192.0.2.9', agora)('report')) ok++;
  }
  assert.equal(ok, DAILY.report * SIGNED_NET_FACTOR);
});

test('sem o contador (testes, preview), sempre pode; contador com defeito não derruba', async () => {
  assert.equal(await quotaFor({}, null, '1.2.3.4')('weather'), true);
  const quebrado = { QUOTA: { idFromName: (k) => k, get: () => ({ take: async () => { throw new Error('fora'); } }) } };
  assert.equal(await quotaFor(quebrado, null, '1.2.3.4')('weather'), true);
});

test('contador fora do ar: balde que protege gasto (IA paga) recusa, os gratuitos seguem', async () => {
  const quebrado = { QUOTA: { idFromName: (k) => k, get: () => ({ take: async () => { throw new Error('fora'); } }) } };
  const log = console.error; console.error = () => {};
  try {
    assert.equal(await quotaFor(quebrado, 'tv1', '1.2.3.4')('transcribe'), false);
    assert.equal(await quotaFor(quebrado, 'tv1', '1.2.3.4')('summary'), false);
    assert.equal(await quotaFor(quebrado, 'tv1', '1.2.3.4')('podcasts'), true);
  } finally { console.error = log; }
});

test('contador fora do ar deixa rastro no log (nunca em silêncio)', async () => {
  const quebrado = { QUOTA: { idFromName: (k) => k, get: () => ({ take: async () => { throw new Error('fora-do-ar'); } }) } };
  const linhas = []; const log = console.error; console.error = (...a) => linhas.push(a.join(' '));
  try { await quotaFor(quebrado, null, '1.2.3.4')('weather'); } finally { console.error = log; }
  assert.ok(linhas.some((l) => l.includes('fora-do-ar')));
});

test('rede de pedido assinado ganha mais (CGNAT)', () => {
  assert.equal(limitFor('weather', 'net:x', true), DAILY.weather * SIGNED_NET_FACTOR);
  assert.equal(limitFor('weather', 'net:x', false), DAILY.weather * NET_FACTOR);
  assert.equal(limitFor('weather', 'id:x', true), DAILY.weather);
});

test('o contador da rede tem nome com hash, nunca o IP', async () => {
  const n = await keyName('net:192.0.2.9');
  assert.ok(n.startsWith('net:') && !n.includes('192'));
  assert.equal(await keyName('id:abc'), 'id:abc');
});

// Anti-repetição de pedido assinado (03/12/2026): o mesmo pedido gravado e repetido é recusado; o formato assinado não mudou.
function envSigs() {
  const vistas = new Map();
  return {
    vistas,
    QUOTA: {
      idFromName: (k) => k,
      get: (k) => ({ once: async (h, ate, agora) => { const c = `${k}|${h}`; if ((vistas.get(c) ?? -1) >= agora) return false; vistas.set(c, ate); return true; } }),
    },
  };
}

test('firstUse: a mesma assinatura só vale uma vez', async () => {
  const { firstUse } = await import('../src/quota.js');
  const env = envSigs(); const agora = 1_000;
  assert.equal(await firstUse(env, 'tv1', 'sigA', 'POST', agora), true);
  assert.equal(await firstUse(env, 'tv1', 'sigA', 'POST', agora + 5), false);   // repetido
  assert.equal(await firstUse(env, 'tv1', 'sigB', 'POST', agora + 5), true);    // outro pedido
  assert.equal(await firstUse(env, 'tv2', 'sigA', 'POST', agora + 5), true);    // outro aparelho
});

test('firstUse: leitura (GET) e ambiente sem Durable Object deixam passar; Durable Object fora do ar não derruba', async () => {
  const { firstUse } = await import('../src/quota.js');
  const env = envSigs();
  assert.equal(await firstUse(env, 'tv1', 'sigA', 'GET', 1), true);
  assert.equal(await firstUse(env, 'tv1', 'sigA', 'GET', 2), true);
  assert.equal(await firstUse(env, 'tv1', 'sigA', 'GET', 2, '/v1/health'), true);
  assert.equal(await firstUse({}, 'tv1', 'sigA', 'POST', 1), true);
  const quebrado = { QUOTA: { idFromName: (k) => k, get: () => ({ once: async () => { throw new Error('fora'); } }) } };
  assert.equal(await firstUse(quebrado, 'tv1', 'sigA', 'POST', 1), true);
});

test('pareamento tem cota diária por aparelho e por rede (cada chute de código gasta um Durable Object)', () => {
  assert.equal(DAILY.pairing, 20);
  assert.equal(limitFor('pairing', 'id:x', true), 20);
  assert.equal(limitFor('pairing', 'net:1.2.3.4', true), 20 * SIGNED_NET_FACTOR);
});

test('quotaFor: o 21º pedido de pareamento do mesmo aparelho é recusado', async () => {
  const env = envFalso();
  const take = quotaFor(env, 'tv1', '1.2.3.4');
  for (let i = 0; i < 20; i++) assert.equal(await take('pairing'), true);
  assert.equal(await take('pairing'), false);
});

test('firstUse: GET de /v1/inbox/pending também vale uma vez; outro GET assinado não', async () => {
  const { firstUse } = await import('../src/quota.js');
  const env = envSigs();
  assert.equal(await firstUse(env, 'tv1', 'sigP', 'GET', 10, '/v1/inbox/pending'), true);
  assert.equal(await firstUse(env, 'tv1', 'sigP', 'GET', 12, '/v1/inbox/pending'), false);   // gravado e repetido
  assert.equal(await firstUse(env, 'tv1', 'sigQ', 'GET', 12, '/v1/inbox/pending'), true);    // novo pedido (outro segundo)
  assert.equal(await firstUse(env, 'tv1', 'sigR', 'GET', 12, '/v1/reports'), true);
  assert.equal(await firstUse(env, 'tv1', 'sigR', 'GET', 13, '/v1/reports'), true);          // GET comum segue livre
});
