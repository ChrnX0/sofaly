// O armazém do cofre (src/vaultStore.js) com o SQLite do Node no lugar do da Cloudflare.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { register } from 'node:module';
import { DatabaseSync } from 'node:sqlite';

const fake = 'data:text/javascript,' + encodeURIComponent(
  'export class DurableObject { constructor(ctx, env) { this.ctx = ctx; this.env = env; } }');
register('data:text/javascript,' + encodeURIComponent(
  `export async function resolve(s, c, next) { return s === 'cloudflare:workers' ? { url: ${JSON.stringify(fake)}, shortCircuit: true } : next(s, c); }`));
const { Vault } = await import('../src/vaultStore.js');
const { KEEP_DAYS, DAY_MS } = await import('../src/vault.js');

function ctx() {
  const db = new DatabaseSync(':memory:');
  const cursor = (rows) => ({ toArray: () => rows, one: () => rows[0] });
  let alarm = null;
  return {
    alarm: () => alarm,
    storage: {
      sql: { exec(q, ...p) { const st = db.prepare(q); return cursor(/^\s*select/i.test(q) ? st.all(...p) : (st.run(...p), [])); } },
      setAlarm: async (t) => { alarm = t; },
      deleteAlarm: async () => { alarm = null; },
    },
  };
}
const NOW = 1_796_000_000_000;

test('put substitui o anterior, agenda a expiração e get devolve o último', async () => {
  const c = ctx(); const v = new Vault(c, {});
  assert.equal(await v.get(), null);
  await v.put('{"a":1}', NOW);
  await v.put('{"a":2}', NOW + 1000);
  assert.equal((await v.get()).data, '{"a":2}');
  assert.deepEqual(await v.meta(), { exists: true, bytes: 7, at: NOW + 1000 });
  assert.equal(c.alarm(), NOW + 1000 + KEEP_DAYS * DAY_MS);
});

test('wipe apaga tudo e cancela o alarme', async () => {
  const c = ctx(); const v = new Vault(c, {});
  await v.put('{"a":1}', NOW);
  await v.wipe();
  assert.equal(await v.get(), null);
  assert.deepEqual(await v.meta(), { exists: false });
  assert.equal(c.alarm(), null);
});

test('alarm apaga só o que passou de KEEP_DAYS', async () => {
  const c = ctx(); const v = new Vault(c, {});
  await v.put('{"a":1}', Date.now() - (KEEP_DAYS + 1) * DAY_MS);
  await v.alarm();
  assert.equal(await v.get(), null);
  await v.put('{"a":1}', Date.now());
  await v.alarm();
  assert.notEqual(await v.get(), null);
});
