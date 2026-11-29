import { test } from 'node:test';
import assert from 'node:assert/strict';

// O Worker importa '@cloudflare/containers', que só existe no runtime da Cloudflare: aqui testamos só a parte pura.
const { runId } = await import('../src/runid.js');

test('id da rodada é a data UTC até o minuto, ordenável', () => {
  assert.equal(runId(Date.UTC(2026, 10, 29, 18, 40, 59)), '20261129T1840');
  assert.ok(runId(Date.UTC(2026, 10, 30, 0, 0)) > runId(Date.UTC(2026, 10, 29, 23, 59)));
});
