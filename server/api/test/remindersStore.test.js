// O armazém dos lembretes (src/remindersStore.js) com o SQLite do Node no lugar do da Cloudflare.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { register } from 'node:module';
import { DatabaseSync } from 'node:sqlite';

const fake = 'data:text/javascript,' + encodeURIComponent(
  'export class DurableObject { constructor(ctx, env) { this.ctx = ctx; this.env = env; } }');
register('data:text/javascript,' + encodeURIComponent(
  `export async function resolve(s, c, next) { return s === 'cloudflare:workers' ? { url: ${JSON.stringify(fake)}, shortCircuit: true } : next(s, c); }`));
const { Reminders } = await import('../src/remindersStore.js');
const { MAX_SENDS_PER_DAY, DAY_MS } = await import('../src/reminders.js');

function ctx() {
  const db = new DatabaseSync(':memory:');
  const cursor = (rows) => ({ toArray: () => rows });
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
const EP = 'https://fcm.googleapis.com/fcm/send/abc';
const it = (id, at, over = {}) => ({ id, at, auth: 'vapid t=a.b.c, k=xyz', body: 'AQID', ...over });
function box(status = 201) {
  const c = ctx(); const r = new Reminders(c, {});
  const calls = [];
  r.send = async (url, init) => { calls.push({ url, init }); return { status: typeof status === 'function' ? status() : status }; };
  return { c, r, calls };
}

test('plan arma o alarme no primeiro item e meta conta sem mostrar conteúdo', async () => {
  const { c, r } = box();
  const out = await r.plan(EP, [it('b', NOW + 2000), it('a', NOW + 1000)], NOW);
  assert.deepEqual(out, { count: 2, next: NOW + 1000 });
  assert.equal(c.alarm(), NOW + 1000);
  assert.deepEqual(await r.meta(), { count: 2, next: NOW + 1000 });
});

test('alarme manda só o que venceu, com o blob em bytes e sem redirecionar, e rearma o próximo', async () => {
  const { c, r, calls } = box();
  await r.plan(EP, [it('a', NOW + 1000), it('b', NOW + 60_000)], NOW);
  await r.alarm(NOW + 1000);
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, EP);
  assert.deepEqual([...calls[0].init.body], [1, 2, 3]);
  assert.equal(calls[0].init.headers['content-encoding'], 'aes128gcm');
  assert.equal(c.alarm(), NOW + 60_000);
  await r.alarm(NOW + 60_000);
  assert.equal(calls.length, 2);
  assert.equal(c.alarm(), null);
  assert.deepEqual(await r.meta(), { count: 0, next: null });
});

test('inscrição morta (410) apaga o plano inteiro; erro do servidor tenta de novo até 3 vezes', async () => {
  const a = box(410);
  await a.r.plan(EP, [it('a', NOW + 1), it('b', NOW + 2)], NOW);
  await a.r.alarm(NOW + 2);
  assert.equal(a.calls.length, 1);
  assert.deepEqual(await a.r.meta(), { count: 0, next: null });

  const b = box(503);
  await b.r.plan(EP, [it('a', NOW + 1)], NOW);
  let t = NOW + 1;
  for (let i = 0; i < 5; i++) { if (b.c.alarm() === null) break; t = b.c.alarm(); await b.r.alarm(t); }
  assert.equal(b.calls.length, 3);
  assert.equal(b.c.alarm(), null);
});

test('item vencido faz tempo não é enviado; sem item, nada fica guardado', async () => {
  const { c, r, calls } = box();
  await r.plan(EP, [it('a', NOW + 1000)], NOW);
  await r.alarm(NOW + 3_600_000);
  assert.equal(calls.length, 0);
  assert.equal(c.alarm(), null);
});

test('teto de envios por dia: o excedente é descartado, e reenviar o plano não zera a conta', async () => {
  const { r, calls } = box();
  const items = Array.from({ length: 20 }, (_, i) => it(`a${i}`, NOW + 1000 + i));
  await r.plan(EP, items, NOW);
  await r.alarm(NOW + 2000);
  assert.equal(calls.length, 20);
  const more = Array.from({ length: 20 }, (_, i) => it(`b${i}`, NOW + 3000 + i));
  await r.plan(EP, more, NOW + 2500);
  await r.alarm(NOW + 4000);
  assert.equal(calls.length, MAX_SENDS_PER_DAY); // 20 + 10; os outros 10 foram descartados
  await r.plan(EP, [it('c', NOW + DAY_MS + 10)], NOW + DAY_MS);
  await r.alarm(NOW + DAY_MS + 10);
  assert.equal(calls.length, MAX_SENDS_PER_DAY + 1); // novo dia, conta zerada
});

test('wipe apaga tudo e cancela o alarme', async () => {
  const { c, r } = box();
  await r.plan(EP, [it('a', NOW + 1000)], NOW);
  await r.wipe();
  assert.deepEqual(await r.meta(), { count: 0, next: null });
  assert.equal(c.alarm(), null);
});

test('apagar e reenviar o plano no mesmo dia não zera o contador de envios', async () => {
  const { r, calls } = box();
  const first = Array.from({ length: MAX_SENDS_PER_DAY }, (_, i) => it('a' + i, NOW + 1000 + i));
  await r.plan(EP, first, NOW);
  await r.alarm(NOW + 5000);
  assert.equal(calls.length, MAX_SENDS_PER_DAY);
  await r.wipe();
  await r.plan(EP, [it('z', NOW + 6000)], NOW + 5500);
  await r.alarm(NOW + 6000);
  assert.equal(calls.length, MAX_SENDS_PER_DAY); // o novo item foi descartado pelo teto
});

test('redirecionamento (3xx) não conta como enviado e encerra o plano', async () => {
  const { r, calls } = box(302);
  await r.plan(EP, [it('a', NOW + 1000), it('b', NOW + 1001)], NOW);
  await r.alarm(NOW + 2000);
  assert.equal(calls.length, 1);
  assert.deepEqual(await r.meta(), { count: 0, next: null });
  const sent = r.sql.exec('SELECT sent FROM home WHERE k = 1').toArray()[0].sent;
  assert.equal(sent, 0);
});

test('falha de rede ao enviar não gasta o teto do dia (só resposta do serviço conta)', async () => {
  const c = ctx(); const r = new Reminders(c, {});
  let n = 0;
  r.send = async () => { n += 1; throw new Error('rede caiu'); };
  const items = Array.from({ length: MAX_SENDS_PER_DAY + 5 }, (_, i) => it(`a${i}`, NOW + 1000 + i));
  await r.plan(EP, items, NOW);
  await r.alarm(NOW + 2000);
  // Antes, cada falha contava como envio: só MAX_SENDS_PER_DAY eram tentados e os 5 últimos eram descartados.
  assert.equal(n, MAX_SENDS_PER_DAY + 5);
  assert.equal((await r.meta()).count, MAX_SENDS_PER_DAY + 5); // todos seguem agendados para nova tentativa
});

// Enquanto o alarme espera o serviço de push, a Cloudflare deixa outro pedido entrar no mesmo objeto.
function boxDuring(status, during) {
  const c = ctx(); const r = new Reminders(c, {});
  const calls = [];
  r.send = async (url, init) => { calls.push({ url, init }); if (calls.length === 1) await during(r); return { status }; };
  return { c, r, calls };
}
const EP2 = 'https://fcm.googleapis.com/fcm/send/novo';

test('plano novo durante o envio: o velho para, o novo fica inteiro e com alarme', async () => {
  const { c, r, calls } = boxDuring(201, (x) => x.plan(EP2, [it('b', NOW + 9000)], NOW + 1500));
  await r.plan(EP, [it('a', NOW + 1000), it('b', NOW + 1001)], NOW);
  await r.alarm(NOW + 2000);
  assert.equal(calls.length, 1);   // "b" mudou de hora: não sai na hora velha
  assert.deepEqual(await r.meta(), { count: 1, next: NOW + 9000 });
  assert.equal(c.alarm(), NOW + 9000);
  assert.equal(r.sql.exec('SELECT sent FROM home WHERE k = 1').toArray()[0].sent, 1);   // o que saiu conta no teto
});

test('inscrição velha morta (410) durante a troca de endereço não apaga o plano novo', async () => {
  for (const status of [410, 404, 302]) {
    const { r } = boxDuring(status, (x) => x.plan(EP2, [it('n', NOW + 9000)], NOW + 1500));
    await r.plan(EP, [it('a', NOW + 1000)], NOW);
    await r.alarm(NOW + 2000);
    assert.deepEqual(await r.meta(), { count: 1, next: NOW + 9000 }, String(status));
    assert.equal(r.sql.exec('SELECT endpoint FROM home WHERE k = 1').toArray()[0].endpoint, EP2);
  }
});

test('desligar os lembretes durante o envio: nenhum outro sai', async () => {
  const { c, r, calls } = boxDuring(201, (x) => x.wipe());
  await r.plan(EP, [it('a', NOW + 1000), it('b', NOW + 1001)], NOW);
  await r.alarm(NOW + 2000);
  assert.equal(calls.length, 1);
  assert.deepEqual(await r.meta(), { count: 0, next: null });
  assert.equal(c.alarm(), null);
});

test('plano reenviado durante o envio com o mesmo lembrete: o que já saiu não sai de novo', async () => {
  const { r, calls } = boxDuring(201, (x) => x.plan(EP, [it('a', NOW + 1000), it('c', NOW + 9000)], NOW + 1500));
  await r.plan(EP, [it('a', NOW + 1000)], NOW);
  await r.alarm(NOW + 2000);
  await r.alarm(NOW + 3000);
  assert.equal(calls.length, 1);
  assert.deepEqual(await r.meta(), { count: 1, next: NOW + 9000 });
});
