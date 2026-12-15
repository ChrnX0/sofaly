// A validação do plano de lembretes (src/reminders.js), puro.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { checkPlan, endpointOk, MAX_ITEMS, MAX_BLOB_B64, HORIZON_MS, STALE_MS } from '../src/reminders.js';

const NOW = 1_796_000_000_000;
const enc = (o) => new TextEncoder().encode(JSON.stringify(o));
const item = (over = {}) => ({ id: 'a1', at: NOW + 60_000, auth: 'vapid t=a.b.c, k=xyz', body: 'AAAA', ...over });
const plan = (items, endpoint = 'https://fcm.googleapis.com/fcm/send/abc') => enc({ v: 1, endpoint, items });

test('só hosts de push conhecidos, em https, sem porta nem usuário', () => {
  for (const ok of ['https://fcm.googleapis.com/fcm/send/x', 'https://updates.push.services.mozilla.com/wpush/v2/x',
    'https://web.push.apple.com/x', 'https://a.push.apple.com/x', 'https://db5.notify.windows.com/x']) assert.equal(endpointOk(ok), true, ok);
  for (const bad of ['http://fcm.googleapis.com/x', 'https://fcm.googleapis.com:8443/x', 'https://u:p@fcm.googleapis.com/x',
    'https://evil.example/x', 'https://fcm.googleapis.com.evil.example/x', 'https://169.254.169.254/x', 'nada']) assert.equal(endpointOk(bad), false, bad);
});

test('plano válido passa; vazio também (apaga o plano)', () => {
  assert.equal(checkPlan(plan([item()]), NOW).ok, true);
  assert.equal(checkPlan(plan([]), NOW).ok, true);
});

test('teto por casa: itens, tamanho do blob, horizonte, atraso, ids repetidos', () => {
  const many = Array.from({ length: MAX_ITEMS + 1 }, (_, i) => item({ id: `i${i}` }));
  assert.equal(checkPlan(plan(many), NOW).error, 'too many');
  assert.equal(checkPlan(plan([item({ body: 'A'.repeat(MAX_BLOB_B64 + 1) })]), NOW).error, 'item body');
  assert.equal(checkPlan(plan([item({ at: NOW + HORIZON_MS + 1 })]), NOW).error, 'item time');
  assert.equal(checkPlan(plan([item({ at: NOW - STALE_MS - 1 })]), NOW).error, 'item time');
  assert.equal(checkPlan(plan([item(), item()]), NOW).error, 'item id');
});

test('cabeçalho e blob mal formados são recusados (nada de quebra de linha no Authorization)', () => {
  assert.equal(checkPlan(plan([item({ auth: 'Bearer x' })]), NOW).error, 'item auth');
  assert.equal(checkPlan(plan([item({ auth: 'vapid t=a\r\nX-Evil: 1' })]), NOW).error, 'item auth');
  assert.equal(checkPlan(plan([item({ body: 'não é base64!' })]), NOW).error, 'item body');
  assert.equal(checkPlan(plan([item({ id: 'a b' })]), NOW).error, 'item id');
  assert.equal(checkPlan(new TextEncoder().encode('{'), NOW).error, 'json');
  assert.equal(checkPlan(enc({ v: 2, endpoint: 'x', items: [] }), NOW).error, 'shape');
});
