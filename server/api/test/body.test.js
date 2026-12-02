import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readCapped, readTextCapped } from '../src/body.js';

// Caça 02/12/2026: corpo sem Content-Length (chunked) era lido inteiro antes de olhar o tamanho.
const chunked = (partes) => new Request('https://api.sofaly.tv/v1/x', {
  method: 'POST', duplex: 'half',
  body: new ReadableStream({ start(c) { for (const p of partes) c.enqueue(new TextEncoder().encode(p)); c.close(); } }),
});

test('para no teto sem Content-Length', async () => {
  const r = chunked(['a'.repeat(600), 'b'.repeat(600)]);
  assert.equal(r.headers.get('content-length'), null);
  assert.equal(await readCapped(r, 1000), null);
});

test('lê o que cabe e o vazio', async () => {
  assert.equal(await readTextCapped(chunked(['olá ', 'mundo']), 1000), 'olá mundo');
  assert.equal((await readCapped(new Request('https://api.sofaly.tv/v1/x'), 10)).byteLength, 0);
});

test('Content-Length declarado acima do teto: recusa sem ler', async () => {
  const r = new Request('https://api.sofaly.tv/v1/x', { method: 'POST', body: 'x'.repeat(20) });
  assert.equal(await readCapped(r, 10), null);
  assert.equal(await readTextCapped(new Request('https://api.sofaly.tv/v1/x', { method: 'POST', body: 'x'.repeat(10) }), 10), 'x'.repeat(10));
});
