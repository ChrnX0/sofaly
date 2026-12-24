// O banco da rede de Sofys (src/fleetStore.js) roda aqui com o SQLite do próprio Node no lugar do da Cloudflare.
// O que se prova (proposta 2A, 02/12/2026): casas contam por rede (/24, /48), 3 códigos por rede por dia, o sal do dia
// some no dia seguinte, e banco cheio apaga o dia mais antigo em vez de recusar.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { register } from 'node:module';
import { DatabaseSync } from 'node:sqlite';
import { DAY_MS, MAX_CODES_PER_NET, netPrefix } from '../src/fleet.js';

const fake = 'data:text/javascript,' + encodeURIComponent(
  'export class DurableObject { constructor(ctx, env) { this.ctx = ctx; this.env = env; } }');
register('data:text/javascript,' + encodeURIComponent(
  `export async function resolve(s, c, next) { return s === 'cloudflare:workers' ? { url: ${JSON.stringify(fake)}, shortCircuit: true } : next(s, c); }`));
const { Fleet } = await import('../src/fleetStore.js');

function ctx(db = new DatabaseSync(':memory:')) {
  const cursor = (rows) => ({ toArray: () => rows, one: () => rows[0] });
  const sql = {
    exec(query, ...params) {
      const st = db.prepare(query);
      return cursor(/^\s*(select|pragma)/i.test(query) ? st.all(...params) : (st.run(...params), []));
    },
  };
  return { db, storage: { sql } };
}

const DAY = 20_000;
const NOW = DAY * DAY_MS + 3600_000;
const packet = (code, n = 1) => ({
  code, app: 482482, device: { maker: 'Google', model: 'Chromecast', platform: 'googletv', abi: '32' },
  cases: Array.from({ length: n }, () => ({
    type: 'CRASH', area: 'shell', target: '', cause: 'network', state: { memory: 'ok', net: 'wifi' },
    tries: [{ tool: 'RECONNECT_SHELL', by: 'rule', result: 'fixed' }], outcome: 'fixed',
  })),
});
const code = (i) => i.toString(16).padStart(16, '0');

test('rede: /24 no IPv4, /48 no IPv6, IPv4 dentro de IPv6 conta como IPv4', () => {
  assert.equal(netPrefix('203.0.113.77'), '203.0.113.0/24');
  assert.equal(netPrefix('2001:db8:abcd:12:1::5'), '2001:db8:abcd::/48');
  assert.equal(netPrefix('2001:db8:abcd:ffff::1'), '2001:db8:abcd::/48');   // outro /64 do mesmo /48
  assert.equal(netPrefix('2001:db8::1'), '2001:db8:0::/48');
  assert.equal(netPrefix('::ffff:198.51.100.9'), '198.51.100.0/24');
  assert.equal(netPrefix(''), 'none');
  assert.equal(netPrefix('lixo'), 'none');
});

test('3 códigos por rede por dia; o mesmo código pode mandar de novo; outra rede passa', async () => {
  const f = new Fleet(ctx(), {});
  for (let i = 0; i < MAX_CODES_PER_NET; i++) assert.equal((await f.add(packet(code(i)), NOW, '203.0.113.0/24')).ok, true);
  assert.deepEqual(await f.add(packet(code(9)), NOW, '203.0.113.0/24'), { ok: false, error: 'network limit' });
  assert.equal((await f.add(packet(code(0), 2), NOW, '203.0.113.0/24')).ok, true);   // reenvio do mesmo código
  assert.equal((await f.add(packet(code(9)), NOW, '198.51.100.0/24')).ok, true);
  // No dia seguinte a rede começa do zero.
  assert.equal((await f.add(packet(code(10)), NOW + DAY_MS, '203.0.113.0/24')).ok, true);
});

test('casas = redes: 3 TVs na mesma rede são 1 casa; mudar o /64 não cria casa nova', async () => {
  const f = new Fleet(ctx(), {});
  for (let i = 0; i < 3; i++) await f.add(packet(code(i)), NOW, netPrefix(`2001:db8:abcd:${i}::1`));
  let s = await f.summary(NOW, '1');
  assert.equal(s.active_homes, 1);
  assert.equal(s.groups[0].homes, 1);
  await f.add(packet(code(5)), NOW, netPrefix('198.51.100.4'));
  s = await f.summary(NOW, '1');
  assert.equal(s.active_homes, 2);
  assert.equal(s.groups[0].homes, 2);
  assert.equal(s.groups[0].cases, 4);
});

test('o banco não guarda IP nem rede, só o hash; o sal do dia some no dia seguinte', async () => {
  const c = ctx();
  const f = new Fleet(c, {});
  await f.add(packet(code(1)), NOW, '203.0.113.0/24');
  const dump = JSON.stringify([
    c.db.prepare('SELECT * FROM cases').all(), c.db.prepare('SELECT * FROM homes').all()]);
  assert.ok(!dump.includes('203.0.113'));
  const net = c.db.prepare('SELECT net FROM homes').get().net;
  assert.match(net, /^[0-9a-f]{16}$/);
  assert.equal(c.db.prepare('SELECT COUNT(*) AS n FROM salts WHERE day = ?').get(DAY).n, 1);
  await f.add(packet(code(2)), NOW + DAY_MS, '198.51.100.0/24');
  assert.equal(c.db.prepare('SELECT COUNT(*) AS n FROM salts WHERE day = ?').get(DAY).n, 0);
  // Mesma rede em outro dia vira outro hash (não dá para seguir a casa).
  await f.add(packet(code(3)), NOW + DAY_MS, '203.0.113.0/24');
  const nets = c.db.prepare('SELECT DISTINCT net FROM homes').all().map((r) => r.net);
  assert.equal(nets.length, 3);
});

test('banco cheio apaga o dia mais antigo; só recusa se o que sobra é de hoje', async () => {
  const f = new Fleet(ctx(), {});
  f.maxRows = 10;
  await f.add(packet(code(1), 6), NOW - 2 * DAY_MS, 'a/24');
  await f.add(packet(code(2), 4), NOW - DAY_MS, 'b/24');
  assert.equal((await f.add(packet(code(3), 5), NOW, 'c/24')).ok, true);   // apaga o dia de 6 linhas
  const s = await f.summary(NOW, '1');
  assert.equal(s.groups[0].cases, 9);
  assert.equal((await f.add(packet(code(4), 5), NOW, 'd/24')).ok, true);   // apaga o de ontem: 5 + 5 = 10 cabe
  assert.equal((await f.summary(NOW, '1')).groups[0].cases, 10);
  assert.deepEqual(await f.add(packet(code(5), 1), NOW, 'e/24'), { ok: false, error: 'full' });   // só sobrou hoje
});

test('banco cheio só com hoje recusa', async () => {
  const f = new Fleet(ctx(), {});
  f.maxRows = 10;
  await f.add(packet(code(1), 8), NOW, 'a/24');
  assert.deepEqual(await f.add(packet(code(2), 5), NOW, 'b/24'), { ok: false, error: 'full' });
});

test('banco de antes do 2A: ganha a coluna e as linhas velhas contam pelo código', async () => {
  const c = ctx();
  c.db.exec('CREATE TABLE cases (day INTEGER NOT NULL, code TEXT NOT NULL, app INTEGER NOT NULL, device TEXT NOT NULL, data TEXT NOT NULL)');
  c.db.exec('CREATE TABLE homes (day INTEGER NOT NULL, code TEXT NOT NULL, PRIMARY KEY (day, code))');
  const p = packet(code(1));
  for (const k of [code(1), code(2)]) {
    c.db.prepare('INSERT INTO homes VALUES (?, ?)').run(DAY, k);
    c.db.prepare('INSERT INTO cases VALUES (?, ?, ?, ?, ?)').run(DAY, k, 1, JSON.stringify(p.device), JSON.stringify(p.cases[0]));
  }
  const f = new Fleet(c, {});
  const s = await f.summary(NOW, '1');
  assert.equal(s.active_homes, 2);
  assert.equal(s.groups[0].homes, 2);
  assert.equal((await f.add(packet(code(3)), NOW, 'x/24')).ok, true);
  assert.equal((await f.summary(NOW, '1')).groups[0].homes, 3);
});

test('casas por dia: redes diferentes por dia, para o resumo do teste fechado', async () => {
  const f = new Fleet(ctx(), {});
  await f.add(packet(code(1), 0), NOW, '203.0.113.0/24');
  await f.add(packet(code(2), 0), NOW, '203.0.113.0/24');   // mesma rede: uma casa
  await f.add(packet(code(3), 0), NOW, '198.51.100.0/24');
  await f.add(packet(code(4), 0), NOW + DAY_MS, '198.51.100.0/24');
  const s = await f.summary(NOW + DAY_MS, '1');
  assert.deepEqual(s.daily_homes, [{ day: DAY, homes: 2 }, { day: DAY + 1, homes: 1 }]);
});

test('a noite apaga o sal de ontem mesmo sem nenhum pacote novo', async () => {
  const c = ctx();
  const f = new Fleet(c, {});
  await f.add(packet(code(1)), NOW, '203.0.113.0/24');
  await f.nightly(NOW + DAY_MS);
  assert.equal(c.db.prepare('SELECT COUNT(*) AS n FROM salts').get().n, 0);
});
