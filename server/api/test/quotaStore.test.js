// Roda com: cd server/api && node --test
// A faxina do contador (src/quotaStore.js) com o SQLite do próprio Node no lugar do da Cloudflare: cada id novo abre um
// objeto para o anti-replay, e ele tem de sumir sozinho quando as assinaturas e os contadores vencem.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { register } from 'node:module';
import { DatabaseSync } from 'node:sqlite';

const fake = 'data:text/javascript,' + encodeURIComponent(
  'export class DurableObject { constructor(ctx, env) { this.ctx = ctx; this.env = env; } }');
register('data:text/javascript,' + encodeURIComponent(
  `export async function resolve(s, c, next) { return s === 'cloudflare:workers' ? { url: ${JSON.stringify(fake)}, shortCircuit: true } : next(s, c); }`));
const { Quota } = await import('../src/quotaStore.js');

function objeto() {
  const db = new DatabaseSync(':memory:');
  let alarme = null; let apagou = 0;
  const cursor = (rows) => ({ toArray: () => rows, one: () => rows[0] });
  const sql = {
    exec(query, ...params) {
      if (!params.length && query.trim().split(';').filter((q) => q.trim()).length > 1) { db.exec(query); return cursor([]); }
      const st = db.prepare(query);
      return cursor(/^\s*select/i.test(query) ? st.all(...params) : (st.run(...params), []));
    },
  };
  const ctx = { storage: { sql, getAlarm: async () => alarme, setAlarm: async (t) => { alarme = t; },
    deleteAll: async () => { apagou++; alarme = null; for (const { name } of db.prepare("SELECT name FROM sqlite_master WHERE type='table'").all()) db.exec(`DROP TABLE "${name}"`); } } };
  return { q: new Quota(ctx, {}), alarme: () => alarme, apagou: () => apagou, db };
}

test('assinatura anotada agenda a faxina e, vencida, o objeto inteiro é apagado', async () => {
  const o = objeto();
  const agora = 1_800_000_000; // segundos
  assert.equal(await o.q.once('h1', agora + 660, agora), true);
  assert.equal(o.alarme(), (agora + 660) * 1000 + 1000, 'alarme logo depois da última assinatura a vencer');
  // Antes de vencer: nada some e o alarme é reagendado.
  await o.q.alarm((agora + 100) * 1000);
  assert.equal(o.apagou(), 0);
  assert.equal(o.db.prepare('SELECT COUNT(*) AS n FROM sigs').get().n, 1);
  // Depois de vencer: sem assinatura e sem contador, apaga tudo.
  await o.q.alarm((agora + 700) * 1000);
  assert.equal(o.apagou(), 1);
});

test('contador do dia segura o objeto até passar o dia seguinte', async () => {
  const o = objeto();
  const dia = 20_500; // dia UTC
  assert.equal(await o.q.take('pairing', 20, dia), true);
  assert.equal(o.alarme(), (dia + 2) * 86_400_000);
  await o.q.alarm((dia + 1) * 86_400_000 + 5_000);   // ainda dentro de "ontem": o contador fica
  assert.equal(o.apagou(), 0);
  await o.q.alarm((dia + 2) * 86_400_000 + 5_000);
  assert.equal(o.apagou(), 1);
});

test('o limite e o anti-replay seguem iguais', async () => {
  const o = objeto();
  assert.equal(await o.q.once('x', 2000, 1000), true);
  assert.equal(await o.q.once('x', 2000, 1000), false);
  for (let i = 0; i < 3; i++) assert.equal(await o.q.take('report', 3, 5), true);
  assert.equal(await o.q.take('report', 3, 5), false);
});

test('o runtime chama alarm({retryCount, isRetry}): o objeto não vira relógio (NaN) e a faxina roda', async () => {
  const o = objeto();
  const agora = Math.floor(Date.now() / 1000) - 10_000; // assinatura já vencida
  await o.q.once('h1', agora, agora);
  await o.q.alarm({ retryCount: 0, isRetry: false });
  assert.equal(o.apagou(), 1);
  const a = objeto();
  await a.q.take('pairing', 20, Math.floor(Date.now() / 86_400_000));
  await a.q.alarm({ retryCount: 1, isRetry: true });   // dentro do dia: não apaga e reagenda em número real
  assert.equal(a.apagou(), 0);
  assert.ok(Number.isFinite(a.alarme()));
});

test('depois da faxina que apaga o objeto, a mesma instância volta a contar e a anotar assinatura', async () => {
  const o = objeto();
  await o.q.once('h1', 2000, 1000);
  await o.q.alarm(3000 * 1000);
  assert.equal(o.apagou(), 1);
  // A Cloudflare mantém a instância viva na memória por um tempo: o construtor não roda de novo.
  assert.equal(await o.q.once('h2', 5000, 4000), true);
  assert.equal(await o.q.once('h2', 5000, 4000), false);
  assert.equal(await o.q.take('report', 1, 5), true);
  assert.equal(await o.q.take('report', 1, 5), false);
  await o.q.alarm({ retryCount: 0, isRetry: false });
  await o.q.alarm({ retryCount: 0, isRetry: false });   // alarme repetido sobre o objeto já apagado não falha
});

test('gasto variável: reserva só o que cabe, acerta para mais ou para menos e zera no outro dia', async () => {
  const o = objeto();
  assert.equal(await o.q.spend('neurons', 60, 100, 5), true);
  assert.equal(await o.q.spend('neurons', 41, 100, 5), false);
  await o.q.adjust('neurons', -20, 5);
  assert.equal(await o.q.spend('neurons', 60, 100, 5), true);
  assert.equal(await o.q.spend('neurons', 1, 100, 5), false);
  assert.equal(await o.q.spend('neurons', 100, 100, 6), true);
  await o.q.adjust('neurons', -500, 6);
  assert.equal(o.db.prepare('SELECT n FROM used WHERE day = 6').get().n, 0);
  assert.ok(o.alarme() > 0);
});
