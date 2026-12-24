import { test } from 'node:test';
import assert from 'node:assert/strict';
import { cleanLang, looksBase64, cleanSegments, parseSummary, handleTranscribe, gatewayOptions, MAX_B64 } from '../src/transcribe.js';

test('idioma e base64', () => {
  assert.equal(cleanLang('pt-BR'), 'pt');
  assert.equal(cleanLang('x1'), '');
  assert.equal(looksBase64('SUQzBAAA'), true);
  assert.equal(looksBase64('SUQz BAA'), false);
  assert.equal(looksBase64('abc'), false);
});

test('trechos do whisper', () => {
  const r = cleanSegments({ segments: [{ start: 0, end: 2.5, text: ' Olá ' }, { start: 3, end: 4, text: '' }, { start: 'x', end: 1, text: 'a' }] });
  assert.deepEqual(r, [{ start: 0, end: 2.5, text: 'Olá' }]);
  assert.deepEqual(cleanSegments(null), []);
});

test('resumo e propaganda', () => {
  const r = parseSummary({ response: 'Claro! {"summary":"  Fala de  vacinas. ","ads":[[10,40],[50,20],[0,900],["a",1]]}' });
  assert.equal(r.summary, 'Fala de vacinas.');
  assert.deepEqual(r.ads, [[10, 40]]);
  assert.deepEqual(parseSummary('sem json'), { summary: '', ads: [] });
});

test('rota: sem IA, grande demais, base64 ruim, cota', async () => {
  const url = new URL('https://api.sofaly.tv/v1/transcribe?lang=pt');
  const req = (body) => new Request(url, { method: 'POST', body });
  assert.equal((await handleTranscribe('transcribe', req('SUQz'), url, {}, { ip: '1' })).status, 503);
  const ok = { AI: { run: async () => ({ segments: [{ start: 1, end: 2, text: 'oi' }] }) } };
  assert.equal((await handleTranscribe('transcribe', req('a'.repeat(MAX_B64 + 4)), url, ok, { ip: '1' })).status, 413);
  assert.equal((await handleTranscribe('transcribe', req('não é base64'), url, ok, { ip: '1' })).status, 400);
  const r = await handleTranscribe('transcribe', req('SUQzBAAA'), url, ok, { ip: '1' });
  assert.deepEqual(await r.json(), { segments: [{ start: 1, end: 2, text: 'oi' }] });
  const cota = { AI: { run: async () => { throw new Error('daily neuron quota exceeded'); } } };
  assert.equal((await handleTranscribe('transcribe', req('SUQzBAAA'), url, cota, { ip: '1' })).status, 429);
  const limitado = { ...ok, TRANSCRIBE_IP_LIMITER: { limit: async () => ({ success: false }) } };
  assert.equal((await handleTranscribe('transcribe', req('SUQzBAAA'), url, limitado, { ip: '1' })).status, 429);
});

test('limitador por IP quebrado recusa a IA paga em vez de ficar sem teto', async () => {
  const url = new URL('https://api.sofaly.tv/v1/transcribe?lang=pt');
  const req = (body) => new Request(url, { method: 'POST', body });
  const ok = { AI: { run: async () => ({ segments: [] }) }, TRANSCRIBE_IP_LIMITER: { limit: async () => { throw new Error('fora'); } } };
  const log = console.error; console.error = () => {};
  try { assert.equal((await handleTranscribe('transcribe', req('SUQzBAAA'), url, ok, { ip: '1' })).status, 429); }
  finally { console.error = log; }
});

// Caça de defeitos 02/12/2026: JSON válido que não é objeto respondia 500 (body.text com body = null).
test('resumo: corpo que não é objeto é 400, não 500', async () => {
  const url = new URL('https://api.sofaly.tv/v1/summary?lang=pt');
  const req = (body) => new Request(url, { method: 'POST', body });
  const ok = { AI: { run: async () => ({ response: '{}' }) } };
  for (const b of ['null', '3', '"texto"', '[]']) {
    assert.equal((await handleTranscribe('summary', req(b), url, ok, { ip: '1' })).status, 400, b);
  }
  assert.equal((await handleTranscribe('summary', req('{"text":"curto"}'), url, ok, { ip: '1' })).status, 400);
});

// Caça 02/12/2026: a cota do dia só conta pedido válido; antes, resumo curto ou Base64 ruim gastava 1 unidade.
test('cota só gasta com pedido válido', async () => {
  const url = new URL('https://api.sofaly.tv/v1/summary?lang=pt');
  const req = (body) => new Request(url, { method: 'POST', body });
  const ok = { AI: { run: async () => ({ response: '{"summary":"ok","ads":[]}' }) } };
  let gastos = 0;
  const take = async () => { gastos++; return true; };
  assert.equal((await handleTranscribe('summary', req('{"text":"curto"}'), url, ok, { ip: '1', take })).status, 400);
  assert.equal((await handleTranscribe('transcribe', req('nao e base64!'), url, ok, { ip: '1', take })).status, 400);
  assert.equal((await handleTranscribe('summary', req('lixo'), url, ok, { ip: '1', take })).status, 400);
  assert.equal(gastos, 0);
  assert.equal((await handleTranscribe('summary', req(JSON.stringify({ text: 'a'.repeat(300) })), url, ok, { ip: '1', take })).status, 200);
  assert.equal(gastos, 1);
});

test('parseSummary: response já vem como objeto (Workers AI com saída em JSON)', () => {
  const r = parseSummary({ response: { summary: 'Fala de  vacinas.', ads: [[10, 40]] } });
  assert.deepEqual(r, { summary: 'Fala de vacinas.', ads: [[10, 40]] });
  assert.deepEqual(parseSummary({ response: null }), { summary: '', ads: [] });
});

test('AI Gateway: só vai o 3º argumento quando AI_GATEWAY_ID existe', async () => {
  assert.equal(gatewayOptions({}), undefined);
  assert.equal(gatewayOptions({ AI_GATEWAY_ID: '  ' }), undefined);
  assert.deepEqual(gatewayOptions({ AI_GATEWAY_ID: 'sofaly' }), { gateway: { id: 'sofaly' } });
  const url = new URL('https://api.sofaly.tv/v1/transcribe?lang=pt');
  const vistos = [];
  const env = { AI_GATEWAY_ID: 'sofaly', AI: { run: async (m, i, o) => { vistos.push(o); return { segments: [] }; } } };
  await handleTranscribe('transcribe', new Request(url, { method: 'POST', body: 'SUQzBAAA' }), url, env, { ip: '1' });
  assert.deepEqual(vistos, [{ gateway: { id: 'sofaly' } }]);
});

test('parseSummary: formato OpenAI (choices[0].message.content), string ou objeto', () => {
  const j = '{"summary":"Fala de  vacinas.","ads":[[10,40]]}';
  assert.deepEqual(parseSummary({ choices: [{ message: { content: j } }] }), { summary: 'Fala de vacinas.', ads: [[10, 40]] });
  assert.deepEqual(parseSummary({ choices: [{ message: { content: { summary: 'Oi', ads: [] } } }] }), { summary: 'Oi', ads: [] });
  // sem content, cai em response
  assert.equal(parseSummary({ choices: [{ message: { content: null } }], response: { summary: 'X', ads: [] } }).summary, 'X');
});

test('teto do dia da IA: soma todas as casas, acerta pela duração e para sem chamar o modelo', async () => {
  let used = 0; let calls = 0;
  const stub = {
    spend: async (_b, n, limit) => { if (used + n > limit) return false; used += n; return true; },
    adjust: async (_b, d) => { used += d; },
  };
  const env = {
    AI_NEURONS_PER_DAY: '1000',
    QUOTA: { idFromName: (n) => n, get: (n) => { assert.equal(n, 'ai:all'); return stub; } },
    AI: { run: async () => { calls++; return { segments: [], transcription_info: { duration: 120 } }; } },
  };
  const audio = 'A'.repeat(2_000_000);   // ~1,5 MB: 2 min a ~100 kbps
  const send = (ip) => handleTranscribe('transcribe', new Request('https://x/v1/transcribe', { method: 'POST', body: audio }), new URL('https://x/v1/transcribe'), env, { ip });
  assert.equal((await send('203.0.113.1')).status, 200);
  assert.equal(used, 94);   // 2 min x 46,63, não a estimativa
  let last; let i = 2;
  do { last = await send(`203.0.113.${i++}`); } while (last.status === 200 && i < 60);
  assert.equal(last.status, 429);
  assert.ok(used <= 1000);
  const before = calls;
  assert.equal((await send('198.51.100.1')).status, 429);
  assert.equal(calls, before);
});

test('teto da IA: modelo que falha devolve a reserva; contador fora do ar recusa', async () => {
  let used = 0;
  const stub = { spend: async (_b, n) => { used += n; return true; }, adjust: async (_b, d) => { used += d; } };
  const QUOTA = { idFromName: (n) => n, get: () => stub };
  const post = (env) => handleTranscribe('transcribe', new Request('https://x/v1/transcribe', { method: 'POST', body: 'A'.repeat(4000) }), new URL('https://x/v1/transcribe'), env, { ip: '203.0.113.1' });
  assert.equal((await post({ QUOTA, AI: { run: async () => { throw new Error('modelo caiu'); } } })).status, 502);
  assert.equal(used, 0);
  let called = false;
  const down = { idFromName: (n) => n, get: () => ({ spend: async () => { throw new Error('fora'); } }) };
  assert.equal((await post({ QUOTA: down, AI: { run: async () => { called = true; return {}; } } })).status, 429);
  assert.equal(called, false);
});
