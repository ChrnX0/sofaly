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
const { KEEP_DAYS, MAX_ROWS, MAX_TESTER_ROWS } = await import('../src/reports.js');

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

test('a conversa do grupo de testadores não enche a fila da TV', async () => {
  const r = new Reports(ctx(), {});
  // Fila já cheia só de relatos do grupo (como antes do teto separado): a TV ainda grava.
  for (let i = 0; i < MAX_ROWS; i++) r.sql.exec('INSERT INTO reports (at, device, data) VALUES (?, ?, ?)', NOW, 'tg-abc', '{}');
  assert.equal((await r.add('0123456789ab', { kind: 'tv', text: 'travou' }, NOW)).ok, true);
  assert.deepEqual(await r.add('tg-abc', { kind: 'tester', text: 'mais um' }, NOW), { ok: false, error: 'full' });
});

test('testadores têm teto próprio; a TV continua com o teto inteiro', async () => {
  const r = new Reports(ctx(), {});
  for (let i = 0; i < MAX_TESTER_ROWS; i++) assert.equal((await r.add('tg-abc', { kind: 'tester', text: 'oi' }, NOW)).ok, true);
  assert.deepEqual(await r.add('tg-def', { kind: 'tester', text: 'oi' }, NOW), { ok: false, error: 'full' });
  for (let i = 0; i < MAX_ROWS - 1; i++) r.sql.exec('INSERT INTO reports (at, device, data) VALUES (?, ?, ?)', NOW, '0123456789ab', '{}');
  assert.equal((await r.add('0123456789ab', { kind: 'tv', text: 'travou' }, NOW)).ok, true);
  assert.deepEqual(await r.add('0123456789ab', { kind: 'tv', text: 'de novo' }, NOW), { ok: false, error: 'full' });
});

test('a noite apaga o relato vencido mesmo sem ninguém mandar nem ler', async () => {
  const r = new Reports(ctx(), {});
  await r.add('0123456789ab', { kind: 'tv', text: 'velho' }, NOW - (KEEP_DAYS + 1) * 86_400_000);
  await r.add('0123456789ab', { kind: 'tv', text: 'novo' }, NOW - 86_400_000);
  // add() também limpa: volta o velho à mão para sobrar só a faxina da noite.
  r.sql.exec('INSERT INTO reports (at, device, data) VALUES (?, ?, ?)', NOW - (KEEP_DAYS + 1) * 86_400_000, 'x', '{}');
  await r.nightly(NOW);
  assert.equal(r.sql.exec('SELECT COUNT(*) AS n FROM reports').one().n, 1);
});
