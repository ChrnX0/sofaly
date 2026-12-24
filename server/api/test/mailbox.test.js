// A caixa postal (src/mailbox.js) roda aqui com o SQLite do próprio Node no lugar do da Cloudflare.
// O que se prova: ler o desafio DNS de um id que nunca existiu não grava nada (antes, criar as tabelas no construtor
// deixava um Durable Object guardado para sempre a cada GET público com um id inventado).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { register } from 'node:module';
import { DatabaseSync } from 'node:sqlite';

// "cloudflare:workers" só existe na Cloudflare: aqui vira uma classe base vazia.
const fake = 'data:text/javascript,' + encodeURIComponent(
  'export class DurableObject { constructor(ctx, env) { this.ctx = ctx; this.env = env; } }');
register('data:text/javascript,' + encodeURIComponent(
  `export async function resolve(s, c, next) { return s === 'cloudflare:workers' ? { url: ${JSON.stringify(fake)}, shortCircuit: true } : next(s, c); }`));
const { Mailbox } = await import('../src/mailbox.js');

// O mesmo jeito de chamar do ctx.storage.sql: exec(sql, ...params) devolve um cursor com toArray() e one().
function storage() {
  const db = new DatabaseSync(':memory:');
  let alarm = null;
  const sql = {
    exec(query, ...raw) {
      // A Cloudflare aceita ArrayBuffer como BLOB; o SQLite do Node só Uint8Array.
      const params = raw.map((v) => (v instanceof ArrayBuffer ? new Uint8Array(v) : v));
      if (!params.length && query.trim().split(';').filter((q) => q.trim()).length > 1) { db.exec(query); return cursor([]); }
      const st = db.prepare(query);
      const rows = /^\s*select/i.test(query) ? st.all(...params) : (st.run(...params), []);
      return cursor(rows);
    },
  };
  const cursor = (rows) => ({ toArray: () => rows, one: () => rows[0] });
  const tables = () => db.prepare("SELECT COUNT(*) AS n FROM sqlite_master WHERE type = 'table'").get().n;
  return {
    ctx: {
      storage: {
        sql, getAlarm: async () => alarm, setAlarm: async (t) => { alarm = t; },
        // Como o da Cloudflare num objeto com SQLite: apaga as tabelas e o alarme.
        deleteAll: async () => {
          for (const { name } of db.prepare("SELECT name FROM sqlite_master WHERE type = 'table'").all()) db.exec(`DROP TABLE "${name}"`);
          alarm = null;
        },
      },
      getWebSockets: () => [],
    },
    tables, alarm: () => alarm,
  };
}

const VALUE = 'a'.repeat(43);

test('ler o desafio de uma caixa nova não grava nada', () => {
  const s = storage();
  const box = new Mailbox(s.ctx, {});
  assert.deepEqual(box.readTxt(), []);
  assert.deepEqual(box.readTxt(), []);
  assert.equal(s.tables(), 0);
});

test('guardar e ler o desafio continua igual', () => {
  const s = storage();
  const box = new Mailbox(s.ctx, {});
  assert.deepEqual(box.setTxt(VALUE), {});
  assert.deepEqual(box.readTxt(), [VALUE]);
  // Outra instância da mesma caixa (a Cloudflare desligou e religou o objeto): as tabelas já existem.
  const again = new Mailbox(s.ctx, {});
  assert.deepEqual(again.readTxt(), [VALUE]);
  again.deleteTxt();
  assert.deepEqual(again.readTxt(), []);
});

test('valor inválido é recusado sem criar tabela', () => {
  const s = storage();
  const box = new Mailbox(s.ctx, {});
  assert.equal(box.setTxt('curto').status, 400);
  assert.equal(s.tables(), 0);
});

test('entregar, listar e confirmar envelope numa caixa que o dono já usou', async () => {
  const s = storage();
  const box = new Mailbox(s.ctx, {});
  box.claim();
  const r = await box.deliver('b'.repeat(20), new Uint8Array([1, 2, 3]).buffer);
  assert.ok(r.id);
  const p = box.pending();
  assert.equal(p.length, 1);
  assert.equal(p[0].from, 'b'.repeat(20));
  assert.equal(p[0].data, 'AQID');
  box.ack([r.id]);
  assert.equal(box.pending().length, 0);
});

test('lista de conhecidos numa caixa nova', async () => {
  const s = storage();
  const box = new Mailbox(s.ctx, {});
  box.setAllowed(['c'.repeat(20)]);
  assert.ok((await box.deliver('c'.repeat(20), new Uint8Array([9]).buffer)).id);
});

const B = 'b'.repeat(20);
const ENV = () => new Uint8Array([1, 2, 3]).buffer;

test('1B: envelope para caixa que o dono nunca usou volta 404 e não grava nada', async () => {
  const s = storage();
  const box = new Mailbox(s.ctx, {});
  assert.deepEqual(await box.deliver(B, ENV()), { error: 'unknown inbox', status: 404 });
  assert.deepEqual(box.readTxt(), []);
  assert.equal(s.tables(), 0);
  assert.equal(s.alarm(), null);
});

test('1B: cada uso do dono marca a caixa, e a marca fica para a próxima instância', async () => {
  const usos = {
    conectar: (b) => b.pending(), confirmar: (b) => b.ack([]), conhecidos: (b) => b.setAllowed([]),
    desafio: (b) => b.setTxt(VALUE), apagarDesafio: (b) => b.deleteTxt(), codigo: (b) => b.claim(),
  };
  for (const [nome, usar] of Object.entries(usos)) {
    const s = storage();
    usar(new Mailbox(s.ctx, {}));
    const depois = new Mailbox(s.ctx, {});   // a Cloudflare desligou e religou o objeto
    assert.ok(depois.isOwned(), nome);
    assert.ok((await depois.deliver(B, ENV())).id, nome);
  }
});

test('1B: setTxt inválido não marca dono', async () => {
  const s = storage();
  const box = new Mailbox(s.ctx, {});
  box.setTxt('curto');
  assert.equal(box.isOwned(), false);
  assert.equal((await box.deliver(B, ENV())).status, 404);
});

// Caixa gravada antes da marca de dono existir: tabelas, envelopes de alguém, sem 'owner'.
function caixaAntiga(s, envelopes) {
  const box = new Mailbox(s.ctx, {});
  box.schema();
  for (let i = 0; i < envelopes; i++) {
    s.ctx.storage.sql.exec('INSERT INTO envelopes VALUES (?, ?, ?, ?, ?)', `e${i}`, B, 1, 1, new Uint8Array([1]));
  }
  return new Mailbox(s.ctx, {});
}

test('1B: caixa antiga sem dono recusa até o dono conectar', async () => {
  const s = storage();
  const box = caixaAntiga(s, 0);
  assert.equal((await box.deliver(B, ENV())).status, 404);
  box.pending();
  assert.ok((await box.deliver(B, ENV())).id);
});

test('1B: alarme apaga caixa antiga sem dono e vazia', async () => {
  const s = storage();
  const box = caixaAntiga(s, 2);   // envelopes vencidos (expires = 1): o alarme apaga e a caixa fica vazia
  await box.alarm();
  assert.equal(s.tables(), 0);
  assert.equal(s.alarm(), null);
  assert.deepEqual(box.readTxt(), []);
  assert.equal(s.tables(), 0);
});

test('1B: alarme não apaga caixa com dono, mesmo vazia', async () => {
  const s = storage();
  const box = new Mailbox(s.ctx, {});
  box.setAllowed([B]);
  await box.alarm();
  assert.ok(s.tables() > 0);
  assert.ok(new Mailbox(s.ctx, {}).isOwned());
  assert.ok((await new Mailbox(s.ctx, {}).deliver(B, ENV())).id);
});

test('page(limit): devolve os mais antigos, more avisa que sobrou, ack libera a próxima página', async () => {
  const s = storage();
  const box = new Mailbox(s.ctx, {});
  box.claim();
  const ids = [];
  for (let i = 0; i < 5; i++) ids.push((await box.deliver('b'.repeat(20), new Uint8Array([i]).buffer)).id);
  const p1 = box.page(2);
  assert.equal(p1.envelopes.length, 2);
  assert.equal(p1.more, true);
  box.ack(p1.envelopes.map((e) => e.id));
  const p2 = box.page(2);
  assert.equal(p2.envelopes.length, 2);
  assert.equal(p2.more, true);
  box.ack(p2.envelopes.map((e) => e.id));
  const p3 = box.page(2);
  assert.equal(p3.envelopes.length, 1);
  assert.equal(p3.more, false);
  assert.equal(box.page(0).envelopes.length, 1);   // sem limite = tudo (cliente antigo)
  assert.equal(box.pending().length, 1);
});

test('envelope guardado: uma conexão já fechada não vira erro para quem mandou nem cala as outras', async () => {
  const s = storage();
  const box = new Mailbox(s.ctx, {});
  box.claim();
  const chegou = [];
  // A Cloudflare ainda devolve em getWebSockets() a conexão que está fechando; send() nela lança TypeError.
  const morta = { send() { throw new TypeError("Can't call WebSocket send() after close()."); } };
  s.ctx.getWebSockets = () => [morta, { send: (m) => chegou.push(JSON.parse(m)) }];
  const r = await box.deliver(B, ENV());
  assert.ok(r.id);
  assert.deepEqual(chegou.map((e) => e.id), [r.id]);
  assert.equal(box.pending().length, 1);
});
