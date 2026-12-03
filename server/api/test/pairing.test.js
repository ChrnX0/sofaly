// O código de pareamento (src/pairing.js) roda aqui com um armazenamento de mentira no lugar do Durable Object.
// O que se prova (checklist do Sofy, 03/12/2026): o código abre uma vez só, vale uma vez só, vence no prazo e o alarme
// apaga o que sobrou (um código gasto ou vencido nunca volta a valer).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { register } from 'node:module';
import { LIMITS } from '../src/rules.js';

const fake = 'data:text/javascript,' + encodeURIComponent(
  'export class DurableObject { constructor(ctx, env) { this.ctx = ctx; this.env = env; } }');
register('data:text/javascript,' + encodeURIComponent(
  `export async function resolve(s, c, next) { return s === 'cloudflare:workers' ? { url: ${JSON.stringify(fake)}, shortCircuit: true } : next(s, c); }`));
const { Pairing } = await import('../src/pairing.js');

function novo() {
  const dados = new Map();
  const estado = { alarme: null };
  const storage = {
    get: async (k) => Array.isArray(k) ? new Map(k.filter((x) => dados.has(x)).map((x) => [x, dados.get(x)])) : dados.get(k),
    put: async (o) => { for (const [k, v] of Object.entries(o)) dados.set(k, v); },
    deleteAll: async () => { dados.clear(); },
    setAlarm: async (t) => { estado.alarme = t; },
  };
  return { p: new Pairing({ storage }, {}), dados, estado };
}

test('abrir guarda a TV, marca o alarme no vencimento e vale ' + LIMITS.pairingTtlSec + ' s', async () => {
  const { p, dados, estado } = novo();
  const antes = Date.now();
  assert.deepEqual(await p.open('tv-1'), {});
  assert.equal(dados.get('tv'), 'tv-1');
  assert.equal(estado.alarme, dados.get('expires'));
  assert.ok(dados.get('expires') >= antes + LIMITS.pairingTtlSec * 1000);
});

test('código já em uso: 409 e a primeira TV continua dona dele', async () => {
  const { p, dados } = novo();
  await p.open('tv-1');
  assert.deepEqual(await p.open('tv-2'), { error: 'code in use', status: 409 });
  assert.equal(dados.get('tv'), 'tv-1');
});

test('usar devolve a TV e gasta o código: a segunda vez é 404', async () => {
  const { p, dados } = novo();
  await p.open('tv-1');
  assert.deepEqual(await p.use(), { tv: 'tv-1' });
  assert.equal(dados.size, 0);
  assert.deepEqual(await p.use(), { error: 'invalid or expired code', status: 404 });
});

test('código vencido: 404 e o resto some', async () => {
  const { p, dados } = novo();
  await p.open('tv-1');
  dados.set('expires', Date.now() - 1);
  assert.deepEqual(await p.use(), { error: 'invalid or expired code', status: 404 });
  assert.equal(dados.size, 0);
});

test('código que nunca abriu: 404', async () => {
  const { p } = novo();
  assert.deepEqual(await p.use(), { error: 'invalid or expired code', status: 404 });
});

test('o alarme apaga tudo, e o mesmo código pode abrir de novo depois', async () => {
  const { p, dados } = novo();
  await p.open('tv-1');
  await p.alarm();
  assert.equal(dados.size, 0);
  assert.deepEqual(await p.open('tv-2'), {});
  assert.equal(dados.get('tv'), 'tv-2');
});
