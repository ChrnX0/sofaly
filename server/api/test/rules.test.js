// Roda com: cd server/api && node --test
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  base32, idFromKey, ID_RE, newCode, CODE_RE, signedText, verifySignature, LIMITS, NONCE_RE,
} from '../src/rules.js';

const b64u = (bytes) => Buffer.from(bytes).toString('base64url');

async function aparelho() {
  const par = await crypto.subtle.generateKey({ name: 'Ed25519' }, true, ['sign', 'verify']);
  const publica = new Uint8Array(await crypto.subtle.exportKey('raw', par.publicKey));
  return { par, publica };
}

async function assinar(par, publica, method, path, time, body) {
  const texto = await signedText(method, path, time, body);
  const sig = new Uint8Array(await crypto.subtle.sign({ name: 'Ed25519' }, par.privateKey, texto));
  return new Headers({ 'x-sofaly-key': b64u(publica), 'x-sofaly-time': String(time), 'x-sofaly-signature': b64u(sig) });
}

test('base32 segue a RFC 4648 (minúsculo, sem preenchimento)', () => {
  assert.equal(base32(new TextEncoder().encode('foobar')), 'mzxw6ytboi');
});

test('id do aparelho tem 20 letras válidas num nome de DNS', async () => {
  const { publica } = await aparelho();
  const id = await idFromKey(publica);
  assert.match(id, ID_RE);
});

test('código de pareamento tem 8 letras sem 0, O, 1, I, L', () => {
  for (let i = 0; i < 200; i++) assert.match(newCode(), CODE_RE);
});

test('assinatura certa passa e devolve o id de quem assinou', async () => {
  const { par, publica } = await aparelho();
  const body = new TextEncoder().encode('envelope cifrado');
  const cab = await assinar(par, publica, 'POST', '/v1/envelope/x', 1000, body);
  const r = await verifySignature({ method: 'POST', path: '/v1/envelope/x', headers: cab, body, nowSec: 1000 });
  assert.equal(r.id, await idFromKey(publica));
});

test('corpo trocado, caminho trocado ou relógio fora = recusado', async () => {
  const { par, publica } = await aparelho();
  const body = new TextEncoder().encode('a');
  const cab = await assinar(par, publica, 'POST', '/v1/envelope/x', 1000, body);
  const base = { method: 'POST', path: '/v1/envelope/x', headers: cab, body, nowSec: 1000 };
  assert.ok((await verifySignature({ ...base, body: new TextEncoder().encode('b') })).error);
  assert.ok((await verifySignature({ ...base, path: '/v1/envelope/y' })).error);
  assert.ok((await verifySignature({ ...base, nowSec: 1000 + LIMITS.clockSkewSec + 1 })).error);
  assert.ok((await verifySignature({ ...base, headers: new Headers() })).error);
});

test('parseJson: sempre um objeto (null, número e texto não derrubam a rota com 500)', async () => {
  const { parseJson } = await import('../src/rules.js');
  const b = (s) => new TextEncoder().encode(s);
  assert.deepEqual(parseJson(b('null')), {});
  assert.deepEqual(parseJson(b('7')), {});
  assert.deepEqual(parseJson(b('"x"')), {});
  assert.deepEqual(parseJson(b('{oops')), {});
  assert.equal(parseJson(b('{"value":"abc"}')).value, 'abc');
  assert.deepEqual(parseJson(b('{"ids":["a"]}')).ids, ['a']);
});

test('#607 allowList: só ids válidos, sem repetir, até o limite', async () => {
  const { allowList, LIMITS } = await import('../src/rules.js');
  const a = 'a'.repeat(20), b = 'b'.repeat(20);
  assert.deepEqual(allowList({ ids: [a, b, a] }), [a, b]);
  assert.deepEqual(allowList({ ids: [] }), []);
  assert.equal(allowList({ ids: ['X'.repeat(20)] }), null);
  assert.equal(allowList({ ids: [7] }), null);
  assert.equal(allowList({}), null);
  assert.equal(allowList({ ids: Array(LIMITS.allowedPerInbox + 1).fill(a) }), null);
});

test('#607 acceptsSender: sem lista vale o de antes; com lista, estranho só até o limite', async () => {
  const { acceptsSender, LIMITS } = await import('../src/rules.js');
  assert.equal(acceptsSender({ listSet: false, known: false, strangerPending: 999 }), true);
  assert.equal(acceptsSender({ listSet: true, known: true, strangerPending: 999 }), true);
  assert.equal(acceptsSender({ listSet: true, known: false, strangerPending: LIMITS.strangerPending - 1 }), true);
  assert.equal(acceptsSender({ listSet: true, known: false, strangerPending: LIMITS.strangerPending }), false);
});

test('nonce opcional: assinatura com nonce confere, sem nonce segue igual, nonce trocado ou inválido recusa', async () => {
  const { par, publica } = await aparelho();
  const body = new TextEncoder().encode('{"ids":["a"]}');
  const assinarCom = async (nonce) => {
    const texto = await signedText('POST', '/v1/inbox/ack', 1000, body, nonce);
    const sig = new Uint8Array(await crypto.subtle.sign({ name: 'Ed25519' }, par.privateKey, texto));
    const h = new Headers({ 'x-sofaly-key': b64u(publica), 'x-sofaly-time': '1000', 'x-sofaly-signature': b64u(sig) });
    if (nonce) h.set('x-sofaly-nonce', nonce);
    return h;
  };
  const base = { method: 'POST', path: '/v1/inbox/ack', body, nowSec: 1000 };
  assert.ok(!(await verifySignature({ ...base, headers: await assinarCom('') })).error, 'sem nonce (TV antiga)');
  assert.ok(!(await verifySignature({ ...base, headers: await assinarCom('abcDEF_-1234') })).error, 'com nonce');
  // o nonce faz parte do que se assina: trocar o cabeçalho depois invalida
  const h = await assinarCom('abcDEF_-1234'); h.set('x-sofaly-nonce', 'outroNonce99');
  assert.equal((await verifySignature({ ...base, headers: h })).error, 'bad signature');
  // tirar o nonce de uma assinatura que o tinha também invalida (não dá para "rebaixar" o pedido)
  const h2 = await assinarCom('abcDEF_-1234'); h2.delete('x-sofaly-nonce');
  assert.equal((await verifySignature({ ...base, headers: h2 })).error, 'bad signature');
  const h3 = await assinarCom(''); h3.set('x-sofaly-nonce', 'curto');
  assert.equal((await verifySignature({ ...base, headers: h3 })).error, 'invalid nonce');
  // dois pedidos iguais no mesmo segundo, com nonces diferentes, têm assinaturas diferentes (anti-replay não confunde)
  assert.notEqual((await assinarCom('nonce0001')).get('x-sofaly-signature'), (await assinarCom('nonce0002')).get('x-sofaly-signature'));
  assert.match('abcDEF_-1234', NONCE_RE);
});
