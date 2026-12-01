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
    ctx: { storage: { sql, getAlarm: async () => alarm, setAlarm: async (t) => { alarm = t; } }, getWebSockets: () => [] },
    tables,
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

test('entregar, listar e confirmar envelope numa caixa nova', async () => {
  const s = storage();
  const box = new Mailbox(s.ctx, {});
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
