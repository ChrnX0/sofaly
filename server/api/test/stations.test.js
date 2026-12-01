// Roda com: cd server/api && node --test
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { cleanHttps, cleanSubmission, handleStationSubmit, handleStationQueue, MAX_NOTE } from '../src/stations.js';

const ok = () => ({ name: 'TV Exemplo', country: 'br', site: 'https://tv.exemplo.com.br/', stream: 'https://live.exemplo.com.br/tv.m3u8',
  contact: 'redacao@exemplo.com.br', represents: true, terms: true, note: 'sinal oficial' });

test('só https com domínio entra; usuário, senha, IP e porta estranha não', () => {
  assert.equal(cleanHttps('https://a.exemplo.com/x.m3u8'), 'https://a.exemplo.com/x.m3u8');
  for (const ruim of ['http://a.exemplo.com', 'https://u:p@a.exemplo.com', 'https://192.168.0.2/x', 'https://a.exemplo.com:8080/x',
    'javascript:alert(1)', 'https://localhost/x', '', null, 'https://a.exemplo.com/' + 'x'.repeat(500)]) assert.equal(cleanHttps(ruim), null, String(ruim));
});

test('o envio conferido guarda só os campos conhecidos e entra como pendente', () => {
  const s = cleanSubmission({ ...ok(), extra: 'não guarda', note: 'x'.repeat(MAX_NOTE + 40) });
  assert.equal(s.country, 'BR');
  assert.equal(s.state, 'pending');
  assert.equal(s.note.length, MAX_NOTE);
  assert.equal(s.extra, undefined);
});

test('sem os dois avisos (representa e termos), sem e-mail válido, país ou endereço: não entra', () => {
  assert.equal(cleanSubmission({ ...ok(), represents: false }), null);
  assert.equal(cleanSubmission({ ...ok(), terms: undefined }), null);
  assert.equal(cleanSubmission({ ...ok(), represents: 'true' }), null);
  assert.equal(cleanSubmission({ ...ok(), contact: 'sem-arroba' }), null);
  assert.equal(cleanSubmission({ ...ok(), country: 'BRA' }), null);
  assert.equal(cleanSubmission({ ...ok(), stream: 'http://x.com/a' }), null);
  assert.equal(cleanSubmission(null), null);
});

test('o texto livre perde e-mail, telefone e link; o e-mail de contato fica só no campo contact', () => {
  const s = cleanSubmission({ ...ok(), note: 'falar com ana@x.com ou 11 98765-4321 em https://x.com/a' });
  assert.ok(!/ana@|98765|https/.test(s.note));
  assert.equal(s.contact, 'redacao@exemplo.com.br');
});

const post = (body, headers = {}) => {
  const t = typeof body === 'string' ? body : JSON.stringify(body);
  return new Request('https://api.sofaly.tv/v1/stations/submit', { method: 'POST', body: t, headers: { 'content-length': String(new TextEncoder().encode(t).length), ...headers } });
};

test('envio inválido não gasta a cota; sem armazém responde 503; grande demais 413', async () => {
  let gastou = 0;
  const take = async () => { gastou++; return true; };
  assert.equal((await handleStationSubmit(post({ nome: 1 }), { STATIONS: {} }, take)).status, 400);
  assert.equal((await handleStationSubmit(post('{ruim'), { STATIONS: {} }, take)).status, 400);
  assert.equal(gastou, 0);
  assert.equal((await handleStationSubmit(post(ok()), {}, take)).status, 503);
  assert.equal((await handleStationSubmit(post({ ...ok(), note: 'x'.repeat(9000) }), { STATIONS: {} }, take)).status, 413);
});

test('envio válido grava; passou da cota, 429; cheio, 503', async () => {
  const guardados = [];
  const env = { STATIONS: { idFromName: () => 'x', get: () => ({ add: async (s) => { guardados.push(s); return { ok: true }; } }) } };
  assert.equal((await handleStationSubmit(post(ok()), env)).status, 201);
  assert.equal(guardados.length, 1);
  assert.equal((await handleStationSubmit(post(ok()), env, async () => false)).status, 429);
  const cheio = { STATIONS: { idFromName: () => 'x', get: () => ({ add: async () => ({ ok: false, error: 'full' }) }) } };
  assert.equal((await handleStationSubmit(post(ok()), cheio)).status, 503);
});

test('a fila só abre com o token', async () => {
  const env = { REPORTS_TOKEN: 'segredo', STATIONS: { idFromName: () => 'x', get: () => ({ list: async () => [{ n: 1 }] }) } };
  const req = (auth) => new Request('https://api.sofaly.tv/v1/stations/queue', { headers: auth ? { authorization: auth } : {} });
  const url = new URL('https://api.sofaly.tv/v1/stations/queue');
  assert.equal((await handleStationQueue(req(), url, env)).status, 401);
  assert.equal((await handleStationQueue(req('Bearer errado'), url, env)).status, 401);
  assert.equal((await handleStationQueue(req('Bearer segredo'), url, env)).status, 200);
  assert.equal((await handleStationQueue(req('Bearer segredo'), url, { STATIONS: env.STATIONS })).status, 503);
});
