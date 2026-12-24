// Site sofaly.tv num navegador de verdade (Sofy, 09/12/2026): o mesmo que scripts/painel-navegador.mjs faz com o painel.
// Serve site/ e passa por todas as páginas de cada língua (e as páginas só em inglês da raiz) em computador (1280x800) e
// celular (390x844), normal e com a letra a 130%. Em cada página confere:
//   1. sem rolagem para o lado;
//   2. todo botão, link, campo e seleção visível tem nome; toda imagem visível tem alt; lang e dir certos;
//   3. nenhum texto cortado (reticências ou altura fixa);
//   4. texto que ficou em inglês numa página traduzida (frase de 3+ palavras igual à da página em inglês de mesmo nome);
//   5. erro de script de verdade.
// Uso: node scripts/site-navegador.mjs [--linguas pt,de] [--letra 1.3] [--chrome /caminho]  (sai 1 se algo falhou)
// Sem --letra e sem --linguas roda a passada normal e depois a de 130% em pt, en, de, ru, cs e ar.
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';
import { createRequire } from 'node:module';
import { auditarLeitor, controleNegativoLeitor } from './guarda-leitor.mjs';

const require = createRequire(import.meta.url);
let pw;
try { pw = require('playwright'); } catch { pw = require('playwright-core'); }
const RAIZ = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const SITE = path.join(RAIZ, 'site');
const args = process.argv.slice(2);
const arg = (n) => { const i = args.indexOf(n); return i >= 0 ? args[i + 1] : null; };
const LETRA = arg('--letra') ? Number(arg('--letra')) : 1;
const PAGINAS_DA_LINGUA = ['index.html', 'features.html', 'plans.html', 'developers.html'];
const todasLinguas = fs.readdirSync(SITE, { withFileTypes: true })
  .filter((d) => d.isDirectory() && fs.existsSync(path.join(SITE, d.name, 'index.html'))).map((d) => d.name).sort();
const LINGUAS = arg('--linguas') ? arg('--linguas').split(',') : ['en', ...todasLinguas];
const raizEn = fs.readdirSync(SITE).filter((f) => f.endsWith('.html'));

const TIPOS = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png', '.svg': 'image/svg+xml',
  '.webp': 'image/webp', '.jpg': 'image/jpeg', '.woff2': 'font/woff2', '.json': 'application/json', '.txt': 'text/plain', '.webmanifest': 'application/manifest+json' };
const servidor = http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');
  let rel = decodeURIComponent(u.pathname).replace(/^\/+/, '');
  if (!rel || rel.endsWith('/')) rel += 'index.html';
  const arq = path.join(SITE, path.normalize(rel));
  if (!arq.startsWith(SITE) || !fs.existsSync(arq) || fs.statSync(arq).isDirectory()) { res.writeHead(404); res.end(); return; }
  res.writeHead(200, { 'Content-Type': TIPOS[path.extname(arq)] || 'application/octet-stream' });
  fs.createReadStream(arq).pipe(res);
});
await new Promise((r) => servidor.listen(0, '127.0.0.1', r));
const BASE = `http://127.0.0.1:${servidor.address().port}/`;

// A caixa que mede tudo numa página já aberta.
// Frases que são iguais ao inglês por coincidência de verdade (a língua escreve assim mesmo).
const IGUAL_DE_VERDADE = { 'Internet per app': ['it', 'nl', 'sv'] };
function medir({ letra, ingles, lingua, igual }) {
  if (letra !== 1) {
    for (const el of document.querySelectorAll('body *')) el.style.removeProperty('font-size');
    const base = new Map([...document.querySelectorAll('body *')].map((el) => [el, parseFloat(getComputedStyle(el).fontSize)]));
    for (const [el, px] of base) el.style.setProperty('font-size', (px * letra) + 'px', 'important');
  }
  const visivel = (el) => { const s = getComputedStyle(el); const b = el.getBoundingClientRect();
    return s.display !== 'none' && s.visibility !== 'hidden' && b.width > 0 && b.height > 0; };
  const nomeDe = (el) => (el.getAttribute('aria-label') || el.getAttribute('title') || el.textContent ||
    (el.id && document.querySelector(`label[for="${CSS.escape(el.id)}"]`)?.textContent) ||
    el.closest('label')?.textContent || el.getAttribute('placeholder') || el.value || '').trim();
  const semNome = [];
  for (const el of document.querySelectorAll('button, a[href], input:not([type=hidden]), select, textarea, [role=button]')) {
    if (!visivel(el)) continue;
    if (el.matches('input[type=checkbox], input[type=radio]') && el.closest('label')) continue;
    if (!nomeDe(el) && !el.querySelector('img[alt]:not([alt=""]), svg[aria-label], svg title')) semNome.push(el.outerHTML.slice(0, 90));
  }
  const semAlt = [...document.querySelectorAll('img')].filter((i) => visivel(i) && !i.hasAttribute('alt')).map((i) => i.src.slice(-40));
  // clientWidth, não innerWidth: no celular o Chrome alarga a janela junto com a página e a sobra dava 0 (igual ao painel, #2338).
  const tela = document.documentElement.clientWidth;
  const largura = document.documentElement.scrollWidth - tela;
  const culpados = largura > 1 ? [...document.querySelectorAll('body *')].filter((el) => {
    if (!visivel(el)) return false;
    const fora = (x) => x.right > tela + 1 || x.left < -1;
    return fora(el.getBoundingClientRect()) && ![...el.children].some((c) => visivel(c) && fora(c.getBoundingClientRect()));
  }).slice(0, 3).map((el) => el.tagName.toLowerCase() + (typeof el.className === 'string' && el.className ? '.' + el.className.split(' ')[0] : '') + ' "' + el.textContent.trim().slice(0, 40) + '"') : [];
  const cortados = [];
  for (const el of document.querySelectorAll('body *')) {
    if (!visivel(el) || el.closest('textarea, pre, [contenteditable], input, select, svg')) continue;
    if (!el.textContent.trim() || [...el.children].some((c) => getComputedStyle(c).display !== 'inline')) continue;
    const s = getComputedStyle(el);
    if (s.clip !== 'auto' || s.position === 'absolute' && el.getBoundingClientRect().width <= 2) continue;
    const nome = el.tagName.toLowerCase() + (typeof el.className === 'string' && el.className ? '.' + el.className.split(' ')[0] : '') + ' ' + el.textContent.trim().slice(0, 40);
    if ((s.textOverflow === 'ellipsis' || (s.whiteSpace === 'nowrap' && /hidden|clip/.test(s.overflowX))) && el.scrollWidth > el.clientWidth + 1) cortados.push(nome);
    else if (/hidden|clip/.test(s.overflowY) && el.scrollHeight > el.clientHeight + 2) cortados.push('↕ ' + nome);
  }
  const sobra = [];
  if (ingles) {
    const set = new Set(ingles);
    const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
    for (let n; (n = w.nextNode());) {
      const t = n.nodeValue.replace(/\s+/g, ' ').trim();
      if (t && !/sofaly\.tv/i.test(t) && set.has(t) && !(igual[t] || []).includes(lingua) && n.parentElement && visivel(n.parentElement) && !n.parentElement.closest('script, style, code, pre')) sobra.push(t.slice(0, 60));
    }
  }
  return { semNome, semAlt, largura, culpados, cortados, sobra, lang: document.documentElement.lang, dir: document.documentElement.dir };
}

// Frases (3+ palavras) de cada página em inglês, para achar o que ficou sem traduzir nas outras línguas.
const PLANTAR = !!arg('--plantar');
const chrome = arg('--chrome');
const navegador = await pw.chromium.launch(chrome ? { executablePath: chrome } : (process.env.CI ? { channel: 'chrome' } : {}));
// Guarda do leitor de tela (Sofy, 09/12/2026): controle negativo primeiro; o detector TEM de achar os três defeitos plantados.
{
  const pc = await navegador.newPage();
  const c = await controleNegativoLeitor(pc);
  await pc.close();
  if (c.falta.length || c.falso.length) { console.log('### Controle da guarda do leitor FALHOU. Não achou: ' + c.falta.join(', ') + '. Falso alarme: ' + c.falso.join(', ')); process.exit(1); }
  console.log('Controle da guarda do leitor: achou os três defeitos plantados e nenhum falso alarme.');
}
async function frasesEn(nomeArq) {
  const ctx = await navegador.newContext({ locale: 'en', viewport: { width: 1280, height: 800 } });
  const p = await ctx.newPage();
  await p.goto(BASE + nomeArq, { waitUntil: 'load' });
  const f = await p.evaluate(() => {
    const out = new Set();
    const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
    for (let n; (n = w.nextNode());) { const t = n.nodeValue.replace(/\s+/g, ' ').trim(); if (!/sofaly\.tv/i.test(t) && t.replace(/Sofaly/g, '').split(/[^A-Za-z]+/).filter((x) => x.length >= 2).length >= 3) out.add(t); }
    return [...out];
  });
  await ctx.close();
  return f;
}
const cacheEn = {};
const VISOES = [
  { nome: 'computador', viewport: { width: 1280, height: 800 } },
  { nome: 'celular', viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, deviceScaleFactor: 1 },
];
const falhas = []; let conferidas = 0;
for (const l of LINGUAS) {
  const paginas = l === 'en' ? raizEn : PAGINAS_DA_LINGUA.filter((f) => fs.existsSync(path.join(SITE, l, f)));
  for (const arq of paginas) {
    const url = l === 'en' ? arq : `${l}/${arq}`;
    let ingles = null;
    if (l !== 'en' && fs.existsSync(path.join(SITE, arq))) ingles = cacheEn[arq] ||= await frasesEn(arq);
    for (const v of VISOES) {
      const ctx = await navegador.newContext({ ...v, locale: l === 'en' ? 'en' : l });
      const page = await ctx.newPage();
      const erros = [];
      page.on('pageerror', (e) => erros.push(e));
      await page.goto(BASE + url, { waitUntil: 'load' });
      await page.waitForTimeout(150);
      if (PLANTAR) await page.evaluate(() => {
        // Controle negativo: dois textos cortados de propósito (reticências e altura fixa) e uma caixa mais larga que o
        // celular. O detector TEM de achar os três.
        document.body.insertAdjacentHTML('beforeend',
          '<div class="larga-plantada" style="width:900px;height:4px">caixa larga plantada</div>' +
          '<p style="width:90px;overflow:hidden;white-space:nowrap;text-overflow:ellipsis">texto plantado bem comprido para passar da caixa</p>' +
          '<div style="width:90px;height:18px;overflow:hidden">outro texto plantado que quebra em varias linhas e perde as de baixo</div>');
      });
      // Perguntas abertas (Sofy, 09/12/2026): o que está dentro de um <details> fechado é invisível para a guarda; o leitor de tela lê tudo.
      await page.evaluate(() => document.querySelectorAll('details').forEach((d) => { d.open = true; }));
      const r = await page.evaluate(medir, { letra: LETRA, ingles, lingua: l, igual: IGUAL_DE_VERDADE });
      // Estrutura da página para quem navega por títulos e regiões: um título principal, uma região principal, títulos sem pular nível.
      const estr = await page.evaluate(() => {
        const niveis = [...document.querySelectorAll('h1, h2, h3, h4, h5, h6')].filter((h) => h.getBoundingClientRect().width > 0 || h.closest('details')).map((h) => +h.tagName[1]);
        const pulos = []; for (let i = 1; i < niveis.length; i++) if (niveis[i] - niveis[i - 1] > 1) pulos.push(`h${niveis[i - 1]}→h${niveis[i]}`);
        // O bloco da outra língua da política (<div lang="pt-BR">) tem o seu próprio título: conta à parte.
        return { h1: [...document.querySelectorAll('h1')].filter((h) => h.closest('[lang]') === document.documentElement).length, principal: document.querySelectorAll('main, [role=main]').length, titulo: document.title.trim(), pulos: [...new Set(pulos)] };
      });
      conferidas++;
      const onde = `${url}/${v.nome}`;
      const leitor = await page.evaluate(auditarLeitor);
      if (leitor.semPapel.length) falhas.push(`${onde}: SEM PAPEL (clica, mas não é botão nem link): ${leitor.semPapel.slice(0, 3).join(' | ')}`);
      if (leitor.soSimbolo.length) falhas.push(`${onde}: NOME SÓ SÍMBOLO: ${leitor.soSimbolo.slice(0, 3).join(' | ')}`);
      if (leitor.repetido.length) falhas.push(`${onde}: NOME REPETIDO sem contexto: ${leitor.repetido.slice(0, 3).join(' | ')}`);
      if (r.largura > 1) falhas.push(`${onde}: rolagem para o lado (${r.largura}px a mais): ${r.culpados.join(' | ')}`);
      if (r.semNome.length) falhas.push(`${onde}: sem nome acessível: ${r.semNome.slice(0, 3).join(' | ')}`);
      if (r.semAlt.length) falhas.push(`${onde}: imagem sem alt: ${r.semAlt.slice(0, 3).join(' | ')}`);
      if (r.cortados.length) falhas.push(`${onde}: texto cortado: ${[...new Set(r.cortados)].slice(0, 4).join(' | ')}`);
      if (r.sobra.length) falhas.push(`${onde}: ficou em inglês: ${[...new Set(r.sobra)].slice(0, 3).join(' | ')}`);
      if (!r.lang) falhas.push(`${onde}: sem lang`);
      if (estr.h1 !== 1) falhas.push(`${onde}: ${estr.h1} títulos principais (h1), deve ser 1`);
      if (estr.principal !== 1) falhas.push(`${onde}: ${estr.principal} regiões principais (main), deve ser 1`);
      if (!estr.titulo) falhas.push(`${onde}: sem <title>`);
      if (estr.pulos.length) falhas.push(`${onde}: títulos pulam nível: ${estr.pulos.slice(0, 3).join(', ')}`);
      if ((l === 'ar') !== (r.dir === 'rtl')) falhas.push(`${onde}: dir="${r.dir}"`);
      for (const e of erros) {
        // Qualquer erro reprova: o site é nosso, e um TypeError no começo deixa a página inicial sem os cartões.
        falhas.push(`${onde}: erro de script: ${e.name}: ${e.message}`.slice(0, 240));
      }
      await ctx.close();
    }
  }
}
// A raiz (inglês) mostrada no idioma que a pessoa escolheu: os links levam às páginas inteiras nesse idioma. E a página
// inicial, que usa setas e roda como o controle da TV, não pode engolir o zoom nem o "voltar" do navegador.
if (LINGUAS.includes('en')) {
  const ctx = await navegador.newContext({ locale: 'en' });
  const page = await ctx.newPage();
  await page.addInitScript(() => localStorage.setItem('sofaly_lang', 'pt'));
  await page.goto(BASE, { waitUntil: 'load' });
  await page.waitForFunction(() => document.documentElement.classList.contains('rdy'));
  const r = await page.evaluate(() => {
    const engoliu = (ev) => { document.body.dispatchEvent(ev); return ev.defaultPrevented; };
    const tecla = (o) => engoliu(new KeyboardEvent('keydown', { bubbles: true, cancelable: true, key: 'ArrowLeft', ...o }));
    const links = { ...document.getElementById('sheet').dataset };
    return { feat: links.feat, help: links.help, seta: tecla({}), voltar: tecla({ altKey: true }) || tecla({ metaKey: true }),
      zoom: engoliu(new WheelEvent('wheel', { bubbles: true, cancelable: true, deltaY: 100, ctrlKey: true })) };
  });
  if (r.feat !== 'pt/features.html' || r.help !== 'help.html?l=pt') falhas.push(`raiz em português: links em outro idioma (${r.feat}, ${r.help})`);
  if (!r.seta) falhas.push('página inicial: a seta sozinha não anda mais nos cartões');
  if (r.voltar) falhas.push('página inicial: engole Alt/Cmd + seta (voltar do navegador)');
  if (r.zoom) falhas.push('página inicial: engole Ctrl + roda (zoom do navegador)');
  await ctx.close();
}
// O arquivo de um idioma não chegou (rede ruim): a página monta no próximo idioma da pessoa, que tem o próprio arquivo.
if (LINGUAS.includes('en')) {
  const ctx = await navegador.newContext({ locale: 'pt-BR' });
  const page = await ctx.newPage();
  await page.addInitScript(() => Object.defineProperty(navigator, 'languages', { get: () => ['pt-BR', 'es'] }));
  await page.route(/\/i18n-pt\./, (r) => r.abort());
  await page.goto(BASE, { waitUntil: 'load' });
  await page.waitForFunction(() => document.documentElement.classList.contains('rdy'));
  const r = await page.evaluate(() => ({ lang: document.documentElement.lang, cartoes: document.querySelectorAll('.card').length }));
  if (r.lang !== 'es' || !r.cartoes) falhas.push(`idioma que não carregou: a página ficou em "${r.lang}" com ${r.cartoes} cartões`);
  await ctx.close();
}
// Árabe: a seta anda para o lado do botão que está na tela (o "mais" fica à esquerda).
if (LINGUAS.includes('ar')) {
  const ctx = await navegador.newContext({ locale: 'ar', viewport: { width: 1280, height: 800 } });
  const page = await ctx.newPage();
  await page.goto(BASE + 'ar/#rest', { waitUntil: 'load' });
  await page.waitForFunction(() => document.documentElement.classList.contains('rdy'));
  const r = await page.evaluate(() => {
    openScreen('settings');
    const x = (a) => document.querySelector(`[data-a=${a}]`).getBoundingClientRect().x, antes = SCR.settings.m, maisADireita = x('inc') > x('dec');
    dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', cancelable: true }));
    return { maisADireita, subiu: SCR.settings.m > antes };
  });
  if (r.maisADireita !== r.subiu) falhas.push('árabe: no alarme de exemplo a seta anda ao contrário dos botões');
  await ctx.close();
}
// Visual compartilhado pela TV (visual.html#código): a página diz todo tamanho de texto que o app oferece. A lista sai do
// próprio app (TamanhoTexto.OPCOES), para um tamanho novo lá não sumir calado aqui.
if (LINGUAS.includes('en')) {
  const kt = fs.readFileSync(path.join(RAIZ, 'core/src/main/kotlin/br/paulo/tvlauncher/settings/TamanhoTexto.kt'), 'utf8');
  const tamanhos = (kt.match(/val OPCOES = listOf\(([\d, ]+)\)/)?.[1] || '').split(',').map(Number).filter(Boolean);
  if (!tamanhos.length) falhas.push('visual.html: não achei TamanhoTexto.OPCOES no app');
  const ctx = await navegador.newContext({ locale: 'en' });
  const page = await ctx.newPage();
  const vistos = new Set();
  for (const x of tamanhos) {
    const codigo = 'sofaly-visual:1:' + Buffer.from(JSON.stringify({ t: 'ESCURO', x })).toString('base64url');
    await page.goto('about:blank');
    await page.goto(BASE + 'visual.html#' + codigo, { waitUntil: 'load' });
    const linha = await page.evaluate(() => [...document.querySelectorAll('#recebido_lista li')].map((li) => li.textContent).find((s) => s.startsWith('Text: ')));
    if (!linha) falhas.push(`visual.html: não diz o tamanho do texto ${x}%`);
    else if (vistos.has(linha)) falhas.push(`visual.html: dois tamanhos com o mesmo nome (${linha})`);
    vistos.add(linha);
  }
  await ctx.close();
}
await navegador.close();
servidor.close();
const linhas = ['## Site no navegador' + (LETRA !== 1 ? ` (letra ${Math.round(LETRA * 100)}%)` : ''), '', `${conferidas} páginas conferidas (${LINGUAS.length} línguas × computador e celular).`, ''];
if (falhas.length) linhas.push(`### ${falhas.length} problema(s)`, '', ...falhas.slice(0, 200).map((f) => '- ' + f), '');
else linhas.push('Nenhum problema.', '');
console.log(linhas.join('\n'));
if (process.env.GITHUB_STEP_SUMMARY) fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, linhas.join('\n') + '\n');
let letraStatus = 0;
if (LETRA === 1 && !arg('--linguas')) {
  const g = spawnSync(process.execPath, [fileURLToPath(import.meta.url), '--letra', '1.3', '--linguas', 'pt,en,de,ru,cs,ar'], { encoding: 'utf8' });
  letraStatus = g.status === 0 ? 0 : 1;   // null = morto por sinal ou saída grande demais: também reprova
  console.log(g.stdout);
}
// Controle negativo dos detectores: com texto cortado e caixa larga plantados o teste TEM de falhar apontando os três.
let controleStatus = 0;
if (LETRA === 1 && !arg('--linguas') && !PLANTAR) {
  const c = spawnSync(process.execPath, [fileURLToPath(import.meta.url), '--plantar', '--linguas', 'en'], { encoding: 'utf8' });
  const achou = /texto plantado bem comprido/.test(c.stdout) && /outro texto plantado/.test(c.stdout)
    && /\/celular: rolagem para o lado/.test(c.stdout);
  if (c.status !== 1 || !achou) { controleStatus = 1; console.log('### Controle dos detectores FALHOU: texto cortado ou caixa larga plantados não foram achados.\n' + c.stdout.slice(0, 600)); }
  else console.log('Controle dos detectores: achou os dois textos cortados e a caixa larga plantados.');
}
process.exit(falhas.length || letraStatus || controleStatus ? 1 : 0);
