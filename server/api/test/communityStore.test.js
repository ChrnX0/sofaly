// O Durable Object das fichas (src/communityStore.js) com SQLite do Node: apaga sozinho depois da janela, e o sal é obrigatório.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { register } from 'node:module';
import { DatabaseSync } from 'node:sqlite';

const fake = 'data:text/javascript,' + encodeURIComponent(
  'export class DurableObject { constructor(ctx, env) { this.ctx = ctx; this.env = env; } }');
register('data:text/javascript,' + encodeURIComponent(
  `export async function resolve(s, c, next) { return s === 'cloudflare:workers' ? { url: ${JSON.stringify(fake)}, shortCircuit: true } : next(s, c); }`));
const { Community } = await import('../src/communityStore.js');
const { handleCommunity, WINDOW_DAYS, DAY_MS } = await import('../src/community.js');

function ctx() {
  const db = new DatabaseSync(':memory:');
  const cursor = (rows) => ({ toArray: () => rows, one: () => rows[0] });
  let alarm = null;
  return { alarmAt: () => alarm, storage: {
    sql: { exec(q, ...p) { const st = db.prepare(q); return cursor(/^\s*select/i.test(q) ? st.all(...p) : (st.run(...p), [])); } },
    getAlarm: async () => alarm, setAlarm: async (t) => { alarm = t; },
  } };
}
const NOW = 1_796_000_000_000;
const rows = (c) => c.storage.sql.exec('SELECT COUNT(*) AS n FROM reports').one().n;

test('o relato agenda o alarme; o alarme apaga o vencido e para quando esvazia', async () => {
  const c = ctx(); const d = new Community(c, {});
  await d.report('casa1', ['com.a.b@1:crashy'], NOW);
  assert.equal(c.alarmAt(), NOW + DAY_MS);
  assert.equal(rows(c), 1);
  await d.alarm(NOW + (WINDOW_DAYS - 1) * DAY_MS);   // ainda dentro da janela: fica e reagenda
  assert.equal(rows(c), 1);
  assert.equal(c.alarmAt(), NOW + (WINDOW_DAYS - 1) * DAY_MS + DAY_MS);
  const antes = c.alarmAt();
  await d.alarm(NOW + (WINDOW_DAYS + 2) * DAY_MS);   // passou da janela, sem novo relato: some
  assert.equal(rows(c), 0);
  assert.equal(c.alarmAt(), antes);                  // vazio: não reagenda
});

test('sem o segredo do sal a ficha é recusada (503) e nada é gravado', async () => {
  let gravou = false;
  const env = { COMMUNITY: { idFromName: () => 'x', get: () => ({ report: async () => { gravou = true; return { ok: true }; } }) } };
  const req = () => new Request('https://api.sofaly.tv/v1/community/lessons', { method: 'POST', body: JSON.stringify({ lessons: [{ pkg: 'com.a.b', ver: 1, kind: 'crashy' }] }) });
  assert.equal((await handleCommunity(req(), env, { ip: '203.0.113.7' })).status, 503);
  assert.equal((await handleCommunity(req(), { ...env, COMMUNITY_SALT: 'curto' }, { ip: '203.0.113.7' })).status, 503);
  assert.equal(gravou, false);
  assert.equal((await handleCommunity(req(), { ...env, COMMUNITY_SALT: 'um-segredo-de-verdade' }, { ip: '203.0.113.7' })).status, 200);
  assert.equal(gravou, true);
});

test('o runtime chama alarm({retryCount, isRetry}): o objeto não vira relógio (NaN)', async () => {
  const c = ctx(); const d = new Community(c, {});
  const hoje = Date.now();
  await d.report('casa1', ['com.a.b@1:crashy'], hoje);
  await d.alarm({ retryCount: 0, isRetry: false });
  assert.equal(rows(c), 1, 'dentro da janela nada some');
  assert.ok(Number.isFinite(c.alarmAt()), 'reagendou com um número de verdade');
});
