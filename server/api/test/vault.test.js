// Cofre de backup (src/vault.js): confere o envelope por cima e as respostas das rotas, com um Durable Object falso.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { checkEnvelope, handleVaultPut, handleVaultGet, handleVaultDelete, MAX_BYTES, ENVELOPE_TYPE } from '../src/vault.js';

const enc = (o) => new TextEncoder().encode(typeof o === 'string' ? o : JSON.stringify(o));
const v1 = { tipo: ENVELOPE_TYPE, versao: 1, voltas: 1, sal: 'a', iv: 'b', dados: 'c2VncmVkbw==' };
const v2 = { tipo: ENVELOPE_TYPE, versao: 2, voltas: 1, porSenha: { sal: 'a' }, recuperacao: { sal: 'b' } };

function fakeEnv(extra = {}) {
  const calls = [];
  let stored = null;
  const box = {
    put: async (text, now) => { calls.push('put'); stored = { data: text, at: now, bytes: text.length }; return { bytes: text.length, at: now }; },
    get: async () => stored,
    meta: async () => (stored ? { exists: true, bytes: stored.bytes, at: stored.at } : { exists: false }),
    wipe: async () => { calls.push('wipe'); stored = null; },
  };
  return { env: { VAULT: { idFromName: (n) => n, get: () => box }, ...extra }, calls };
}

test('envelope v1 e v2 válidos passam', () => {
  assert.equal(checkEnvelope(enc(v1)).ok, true);
  assert.equal(checkEnvelope(enc(v2)).ok, true);
});

test('envelope ruim é recusado com o motivo', () => {
  assert.equal(checkEnvelope(enc('')).error, 'empty');
  assert.equal(checkEnvelope(new Uint8Array(MAX_BYTES + 1)).error, 'too large');
  assert.equal(checkEnvelope(enc('não é json')).error, 'json');
  assert.equal(checkEnvelope(new Uint8Array([0xff, 0xfe])).error, 'json');
  assert.equal(checkEnvelope(enc({ ...v1, tipo: 'outro' })).error, 'type');
  assert.equal(checkEnvelope(enc({ ...v1, versao: 3 })).error, 'version');
  assert.equal(checkEnvelope(enc({ ...v1, dados: '' })).error, 'shape');
  assert.equal(checkEnvelope(enc({ ...v2, recuperacao: null })).error, 'shape');
});

test('PUT guarda, GET devolve igual e meta não traz o conteúdo', async () => {
  const { env } = fakeEnv();
  const put = await handleVaultPut(enc(v1), env, 'tv1');
  assert.equal(put.status, 201);
  const got = await handleVaultGet(new URL('https://x/v1/vault'), env, 'tv1');
  assert.deepEqual(await got.json(), v1);
  const meta = await (await handleVaultGet(new URL('https://x/v1/vault?meta=1'), env, 'tv1')).json();
  assert.equal(meta.exists, true);
  assert.equal(meta.data, undefined);
});

test('GET sem cofre dá 404; depois do DELETE some', async () => {
  const { env } = fakeEnv();
  assert.equal((await handleVaultGet(new URL('https://x/v1/vault'), env, 'tv1')).status, 404);
  await handleVaultPut(enc(v1), env, 'tv1');
  assert.equal((await handleVaultDelete(env, 'tv1')).status, 200);
  assert.equal((await handleVaultGet(new URL('https://x/v1/vault'), env, 'tv1')).status, 404);
});

test('envelope inválido não gasta cota nem chega ao armazém', async () => {
  const { env, calls } = fakeEnv();
  let taken = 0;
  const take = async () => { taken++; return true; };
  assert.equal((await handleVaultPut(enc({ x: 1 }), env, 'tv1', take)).status, 400);
  assert.equal((await handleVaultPut(new Uint8Array(MAX_BYTES + 1), env, 'tv1', take)).status, 413);
  assert.equal(taken, 0);
  assert.deepEqual(calls, []);
});

test('cota estourada dá 429 e não grava', async () => {
  const { env, calls } = fakeEnv();
  const no = async () => false;
  assert.equal((await handleVaultPut(enc(v1), env, 'tv1', no)).status, 429);
  assert.equal((await handleVaultGet(new URL('https://x/v1/vault'), env, 'tv1', no)).status, 429);
  assert.deepEqual(calls, []);
});

test('kill-switch: PUT e GET param, mas DELETE continua funcionando', async () => {
  const { env, calls } = fakeEnv({ VAULT_DISABLED: '1' });
  assert.equal((await handleVaultPut(enc(v1), env, 'tv1')).status, 503);
  assert.equal((await handleVaultGet(new URL('https://x/v1/vault'), env, 'tv1')).status, 503);
  assert.equal((await handleVaultDelete(env, 'tv1')).status, 200);
  assert.deepEqual(calls, ['wipe']);
});

test('sem binding VAULT tudo responde 503', async () => {
  assert.equal((await handleVaultPut(enc(v1), {}, 'tv1')).status, 503);
  assert.equal((await handleVaultDelete({}, 'tv1')).status, 503);
});
