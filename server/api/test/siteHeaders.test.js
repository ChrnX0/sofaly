// Cabeçalhos de segurança do sofaly.tv (site/_headers) e a CSP contra o que o site realmente carrega (04/12/2026).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const SITE = join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..', 'site');
const headers = Object.fromEntries(readFileSync(join(SITE, '_headers'), 'utf8').split('\n')
  .filter((l) => /^\s+[A-Za-z-]+:/.test(l)).map((l) => { const i = l.indexOf(':'); return [l.slice(0, i).trim().toLowerCase(), l.slice(i + 1).trim()]; }));
const csp = Object.fromEntries(headers['content-security-policy'].split(';').map((d) => d.trim().split(/\s+/)).map(([k, ...v]) => [k, v]));

test('site/_headers tem os cabeçalhos de segurança', () => {
  assert.equal(headers['x-content-type-options'], 'nosniff');
  assert.equal(headers['x-frame-options'], 'SAMEORIGIN');
  assert.equal(headers['referrer-policy'], 'strict-origin-when-cross-origin');
  assert.match(headers['strict-transport-security'], /^max-age=\d{7,}$/);
  assert.ok(!/includeSubDomains/i.test(headers['strict-transport-security']), 'os nomes <id>.lan.sofaly.tv não podem ficar presos');
  assert.match(headers['permissions-policy'], /camera=\(\)/);
  assert.equal(headers['cross-origin-opener-policy'], 'same-origin');
});

test('CSP: fechada ao próprio site, sem curinga, sem eval, sem plugin', () => {
  assert.deepEqual(csp['default-src'], ["'self'"]);
  assert.deepEqual(csp['object-src'], ["'none'"]);
  assert.deepEqual(csp['base-uri'], ["'self'"]);
  assert.deepEqual(csp['frame-ancestors'], ["'self'"]);
  const tudo = headers['content-security-policy'];
  assert.ok(!tudo.includes('unsafe-eval'));
  assert.ok(!/(^|\s)(\*|https:|http:)(\s|;|$)/.test(tudo), 'nada de curinga nem de qualquer https');
});

function arquivos(dir) {
  return readdirSync(dir).flatMap((n) => { const p = join(dir, n); return statSync(p).isDirectory() ? arquivos(p) : [p]; });
}

test('todo endereço de fora que o site usa está liberado na CSP', () => {
  const liberado = (dir, host) => (csp[dir] ?? csp['default-src']).some((v) => v === `https://${host}`);
  const falhas = new Set();
  for (const f of arquivos(SITE).filter((p) => /\.(html|css|js)$/.test(p))) {
    const t = readFileSync(f, 'utf8');
    for (const m of t.matchAll(/<link[^>]+rel="stylesheet"[^>]+href="https:\/\/([^/"]+)/g)) if (!liberado('style-src', m[1])) falhas.add(`${f}: css ${m[1]}`);
    for (const m of t.matchAll(/url\(\s*["']?https:\/\/([^/"')]+)/g)) if (!liberado('font-src', m[1]) && !liberado('img-src', m[1])) falhas.add(`${f}: url() ${m[1]}`);
    for (const m of t.matchAll(/fetch\(\s*["']https:\/\/([^/"']+)/g)) if (!liberado('connect-src', m[1])) falhas.add(`${f}: fetch ${m[1]}`);
    for (const m of t.matchAll(/<script[^>]+src="https:\/\/([^/"]+)/g)) if (!liberado('script-src', m[1])) falhas.add(`${f}: script ${m[1]}`);
    for (const m of t.matchAll(/<(?:iframe|img|video|source)[^>]+src="https:\/\/([^/"]+)/g)) if (!liberado('frame-src', m[1]) && !liberado('img-src', m[1]) && !liberado('media-src', m[1])) falhas.add(`${f}: src ${m[1]}`);
    for (const m of t.matchAll(/<form[^>]+action="https?:\/\//g)) falhas.add(`${f}: form para fora`);
  }
  assert.deepEqual([...falhas], []);
});

test('CSP libera o Web Analytics que a Cloudflare injeta no site (não está no código, só em produção)', () => {
  assert.ok(csp['script-src'].includes('https://static.cloudflareinsights.com'));
  assert.ok(csp['connect-src'].includes('https://cloudflareinsights.com'));
});
