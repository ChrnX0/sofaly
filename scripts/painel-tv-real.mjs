// Painel web contra a TV DE VERDADE (21/11/2026, teste da Sala depois da refatoração C).
//
// O painel-navegador.mjs usa uma TV de mentira (dados mínimos). Este abre o painel da TV na rede de casa num Chromium,
// entra pela própria API do painel (a função chamar() do app.js, o mesmo caminho do botão Entrar) e passa por TODAS
// as páginas em computador e celular. Em cada página anota:
//   - erro de script (pageerror) e erro no console;
//   - pedido à TV que voltou com erro (status >= 400) ou falhou;
//   - rolagem para o lado;
//   - uma foto (pasta --fotos), para olhar depois.
// Só LÊ: troca de aba e espera carregar; não aperta botão nenhum dentro das páginas.
// Uso (no computador da casa): PAINEL_PIN=... node scripts/painel-tv-real.mjs --tv http://192.168.x.y:8080/ --fotos pasta
// O PIN vem só da variável de ambiente: nunca do repositório nem da linha de comando (fica no histórico do terminal).
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
let pw;
try { pw = require('playwright'); } catch { pw = require('playwright-core'); }

const args = process.argv.slice(2);
const arg = (n) => { const i = args.indexOf(n); return i >= 0 ? args[i + 1] : null; };
const BASE = arg('--tv');
const FOTOS = arg('--fotos');
const PIN = process.env.PAINEL_PIN;
if (!BASE || !PIN) { console.error('uso: PAINEL_PIN=... node scripts/painel-tv-real.mjs --tv http://<tv>:8080/ [--fotos pasta] [--chrome caminho]'); process.exit(2); }
if (FOTOS) fs.mkdirSync(FOTOS, { recursive: true });

// --linguas pt,en,ar: repete a passada em cada língua (o painel escolhe a língua pelo navegador). Sem a opção, só pt-BR.
const LINGUAS = arg('--linguas') ? arg('--linguas').split(',') : ['pt'];
const VISOES = [
  { nome: 'computador', viewport: { width: 1280, height: 800 } },
  { nome: 'celular', viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, deviceScaleFactor: 1 },
];

const chrome = arg('--chrome');   // um Chromium já instalado (playwright-core não baixa navegador)
const navegador = await pw.chromium.launch(chrome ? { executablePath: chrome } : {});
const achados = [];
let paginasVistas = 0;

for (const l of LINGUAS) for (const v0 of VISOES) {
  const v = { ...v0, nome: `${l}/${v0.nome}` };
  const { nome: _n, ...opcoes } = v;
  const ctx = await navegador.newContext({ ...opcoes, locale: l === 'pt' ? 'pt-BR' : l, serviceWorkers: 'block' });
  const page = await ctx.newPage();
  let onde = `${v.nome}/entrada`;
  page.on('pageerror', (e) => achados.push(`${onde}: erro de script: ${e.name}: ${e.message}`.slice(0, 220)));
  page.on('console', (m) => { if (m.type() === 'error') achados.push(`${onde}: console: ${m.text()}`.slice(0, 220)); });
  page.on('response', (r) => {
    const u = new URL(r.url());
    if (r.status() >= 400 && u.pathname !== '/api/eventos') achados.push(`${onde}: ${r.request().method()} ${u.pathname} -> ${r.status()}`);
  });
  page.on('requestfailed', (r) => {
    const u = new URL(r.url());
    if (u.pathname !== '/api/eventos') achados.push(`${onde}: pedido falhou ${u.pathname}: ${r.failure()?.errorText}`);
  });
  await page.goto(BASE, { waitUntil: 'load' });
  await page.waitForFunction(() => typeof chamar === 'function', null, { timeout: 15000 });
  // O painel pode recarregar a página sozinho ao abrir; se o contexto some no meio, espera assentar e tenta de novo.
  for (let t = 0; ; t++) {
    try { await page.evaluate((pin) => chamar('POST', '/api/entrar', { pin }), PIN); break; }
    catch (e) { if (t >= 3 || !/context was destroyed|navigation/i.test(e.message)) throw e; await page.waitForLoadState('load'); await page.waitForTimeout(500); }
  }
  await page.goto(BASE, { waitUntil: 'load' });
  await page.waitForFunction(() => !document.getElementById('telaPainel').hidden, null, { timeout: 20000 });
  const paginas = await page.evaluate(() => Object.keys(PAGINAS));
  for (const p of paginas) {
    onde = `${v.nome}/${p}`;
    await page.evaluate((n) => mudarAba(n, false), p);
    await page.waitForLoadState('networkidle', { timeout: 8000 }).catch(() => {});
    await page.waitForTimeout(600);
    const largura = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    if (largura > 1) achados.push(`${onde}: rolagem para o lado (${largura}px)`);
    // Língua e direção da página, botão/campo sem nome para o leitor de tela e texto cortado com reticências.
    const q = await page.evaluate(() => {
      const vis = (el) => { const s = getComputedStyle(el); const b = el.getBoundingClientRect(); return s.display !== 'none' && s.visibility !== 'hidden' && b.width > 0 && b.height > 0; };
      const nome = (el) => (el.getAttribute('aria-label') || el.getAttribute('title') || el.textContent || (el.id && document.querySelector(`label[for="${CSS.escape(el.id)}"]`)?.textContent) || el.closest('label')?.textContent || el.getAttribute('placeholder') || el.value || '').trim();
      const semNome = [...document.querySelectorAll('button, a[href], input:not([type=hidden]), select, textarea, [role=button]')].filter((el) => vis(el) && !(el.matches('input[type=checkbox], input[type=radio]') && el.closest('label')) && !nome(el)).map((el) => el.outerHTML.slice(0, 80));
      const cortados = [...document.querySelectorAll('body *')].filter((el) => vis(el) && el.textContent.trim() && ![...el.children].some((c) => getComputedStyle(c).display !== 'inline') && getComputedStyle(el).textOverflow === 'ellipsis' && el.clientWidth > 1 && el.scrollWidth > el.clientWidth + 1).map((el) => el.textContent.trim().slice(0, 50));
      return { lang: document.documentElement.lang, dir: document.documentElement.dir, semNome, cortados };
    });
    if (l !== 'pt' && q.lang !== l) achados.push(`${onde}: lang="${q.lang}"`);
    if ((l === 'ar') !== (q.dir === 'rtl')) achados.push(`${onde}: dir="${q.dir}"`);
    if (q.semNome.length) achados.push(`${onde}: sem nome acessível: ${q.semNome.slice(0, 3).join(' | ')}`);
    if (q.cortados.length) achados.push(`${onde}: texto cortado: ${[...new Set(q.cortados)].slice(0, 3).join(' | ')}`);
    if (FOTOS) await page.screenshot({ path: path.join(FOTOS, `${v.nome.replace('/', '-')}-${p}.png`) });
    paginasVistas++;
  }
  await ctx.close();
}
await navegador.close();

console.log(`## Painel da TV de verdade\n\n${paginasVistas} páginas vistas (${LINGUAS.length} língua(s), computador e celular).\n`);
console.log(achados.length ? [...new Set(achados)].map((a) => '- ' + a).join('\n') : 'Nenhum problema.');
process.exit(achados.length ? 1 : 0);
