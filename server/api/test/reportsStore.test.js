// A fila de relatos (src/reportsStore.js) com o SQLite do Node no lugar do da Cloudflare: relatos e enquetes.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { register } from 'node:module';
import { DatabaseSync } from 'node:sqlite';

const fake = 'data:text/javascript,' + encodeURIComponent(
  'export class DurableObject { constructor(ctx, env) { this.ctx = ctx; this.env = env; } }');
register('data:text/javascript,' + encodeURIComponent(
  `export async function resolve(s, c, next) { return s === 'cloudflare:workers' ? { url: ${JSON.stringify(fake)}, shortCircuit: true } : next(s, c); }`));
const { Reports, POLL_KEEP_DAYS } = await import('../src/reportsStore.js');

function ctx() {
  const db = new DatabaseSync(':memory:');
  const cursor = (rows) => ({ toArray: () => rows, one: () => rows[0] });
  return { storage: { sql: { exec(q, ...p) { const st = db.prepare(q); return cursor(/^\s*select/i.test(q) ? st.all(...p) : (st.run(...p), [])); } } } };
}

const NOW = 1_796_000_000_000;

test('relato de testador entra numerado e volta na lista', async () => {
  const r = new Reports(ctx(), {});
  assert.deepEqual(await r.add('tg-abc', { kind: 'tester', text: 'travou' }, NOW), { ok: true, n: 1 });
  assert.deepEqual(await r.add('tg-abc', { kind: 'tester', text: 'de novo' }, NOW), { ok: true, n: 2 });
  const l = await r.list(1, NOW);
  assert.equal(l.length, 1);
  assert.deepEqual(l[0], { n: 2, at: NOW, device: 'tg-abc', kind: 'tester', text: 'de novo' });
});

test('enquete: só a nossa recebe contagem, e some depois de POLL_KEEP_DAYS', async () => {
  const r = new Reports(ctx(), {});
  await r.addPoll('p1', NOW, 'Gostou?', ['Sim', 'Não']);
  assert.deepEqual(await r.setPollCounts('p1', [3, 1], 4, false), { ok: true });
  assert.deepEqual(await r.setPollCounts('estranha', [9], 9, false), { ok: false });
  const [p] = await r.polls(NOW);
  assert.deepEqual(p, { id: 'p1', at: NOW, question: 'Gostou?', options: ['Sim', 'Não'], counts: [3, 1], voters: 4, closed: false });
  assert.equal((await r.polls(NOW + (POLL_KEEP_DAYS + 1) * 86_400_000)).length, 0);
});
