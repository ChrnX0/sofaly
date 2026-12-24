// Elevação 18.4 (17/11/2026): o painel web num navegador de verdade (Chromium), sem TV.
//
// Serve app/src/main/assets/painel/ com uma TV de mentira (/api/* responde com dados mínimos), entra direto
// (/api/estado diz logado) e passa por TODAS as páginas do painel em:
//   - computador (1280x800) e celular (390x844, toque);
//   - as 27 línguas do painel (pt + as 26 de i18n-*.js; árabe da direita para a esquerda).
// Em cada página confere:
//   1. sem rolagem para o lado (a página cabe na largura);
//   2. acessibilidade básica: todo botão, link, campo e seleção visível tem nome (texto, aria-label, title ou
//      <label>); toda imagem visível tem alt; o idioma da página (lang) e a direção (dir) estão certos;
//   3. nenhum texto visível da tabela de tradução ficou em português (fora do pt);
//   4. nenhum texto cortado com "…" (24/11/2026: o menu lateral cortava "Home and automations" até em inglês);
//   5. nenhum erro de script de verdade (SyntaxError/ReferenceError). TypeError por causa da TV de mentira (dado
//      faltando) só vai para o relatório.
// Uso: node scripts/painel-navegador.mjs [--linguas en,ar] [--chrome /caminho]  (sai 1 se algo falhou)
// No CI (painel.yml) usa o Chrome que já vem no runner (playwright-core, sem baixar navegador).
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';
import { auditarLeitor, controleNegativoLeitor } from './guarda-leitor.mjs';
import { RESPOSTAS } from './painel-tv-falsa.mjs';
import { ESTADOS, RESTAURAR_ESTADO, listaDeEstados, abrirTela, fecharTela } from './painel-estados.mjs';

const require = createRequire(import.meta.url);
let pw;
try { pw = require('playwright'); } catch { pw = require('playwright-core'); }

const RAIZ = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const PAINEL = path.join(RAIZ, 'app/src/main/assets/painel');
const args = process.argv.slice(2);
const arg = (n) => { const i = args.indexOf(n); return i >= 0 ? args[i + 1] : null; };
const TODAS = ['pt', 'en', 'es', 'fr', 'de', 'it', 'pl', 'ru', 'tr', 'ar', 'hi', 'id', 'ja', 'ko', 'zh',
  'nl', 'sv', 'da', 'nb', 'fi', 'cs', 'el', 'hu', 'ro', 'uk', 'vi', 'th'];
// --letra 1.3: letra a 130% (Sofy, 09/12/2026): multiplica o tamanho de cada texto; quem usa letra grande não pode ter texto cortado nem rolagem lateral.
const LETRA = arg('--letra') ? Number(arg('--letra')) : 1;
const LINGUAS = arg('--linguas') ? arg('--linguas').split(',') : TODAS;

// ---------- a TV de mentira ----------
const TIPOS = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png',
  '.woff2': 'font/woff2', '.webmanifest': 'application/manifest+json', '.txt': 'text/plain' };
const servidor = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
  if (url.pathname.startsWith('/api/')) {
    if (url.pathname === '/api/eventos') { res.writeHead(204); res.end(); return; }
    const corpo = RESPOSTAS[url.pathname] || {};
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify(corpo));
    return;
  }
  const nome = url.pathname === '/' ? 'index.html' : url.pathname.slice(1);
  const arq = path.join(PAINEL, path.normalize(nome).replace(/^(\.\.[/\\])+/, ''));
  if (!arq.startsWith(PAINEL) || !fs.existsSync(arq) || fs.statSync(arq).isDirectory()) { res.writeHead(404); res.end(); return; }
  res.writeHead(200, { 'Content-Type': TIPOS[path.extname(arq)] || 'application/octet-stream' });
  fs.createReadStream(arq).pipe(res);
});
await new Promise((r) => servidor.listen(0, '127.0.0.1', r));
const BASE = `http://127.0.0.1:${servidor.address().port}/`;

// Textos do painel que precisam de tradução: as chaves de TODAS as tabelas (texto em português) que alguma língua
// traduz para algo diferente, menos as que a língua [l] mantém iguais de propósito ("Backup", "Wi-Fi").
// Texto que sumiu da tabela de uma língua só também aparece aqui (vem das outras).
function tabela(l) {
  const t = fs.readFileSync(path.join(PAINEL, `i18n-${l}.js`), 'utf8');
  const m = new Map();
  for (const linha of t.split('\n')) {
    const r = linha.match(/^("(?:[^"\\]|\\.)*"):("(?:[^"\\]|\\.)*"),?$/);
    if (r) m.set(JSON.parse(r[1]), JSON.parse(r[2]));
  }
  return m;
}
const TABELAS = Object.fromEntries(TODAS.filter((l) => l !== 'pt').map((l) => [l, tabela(l)]));
const TRADUZIVEIS = new Set(Object.values(TABELAS).flatMap((m) => [...m].filter(([k, v]) => k !== v).map(([k]) => k)));
function chavesTraduzidas(l) {
  const propria = TABELAS[l];
  // Fora também o texto que já É uma tradução desta língua: em espanhol "Desligar" vira "Apagar", que por acaso é
  // outra chave em português.
  const valores = new Set(propria.values());
  return new Set([...TRADUZIVEIS].filter((k) => propria.get(k) !== k && !valores.has(k)));
}

const VISOES = [
  { nome: 'computador', viewport: { width: 1280, height: 800 } },
  { nome: 'celular', viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, deviceScaleFactor: 1 },
];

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
const falhas = [];
const avisos = new Set();
let conferidas = 0;

for (const l of LINGUAS) {
  const chaves = l === 'pt' ? new Set() : chavesTraduzidas(l);
  for (const v of VISOES) {
    const ctx = await navegador.newContext({ ...v, locale: l === 'pt' ? 'pt-BR' : l, serviceWorkers: 'block' });
    const page = await ctx.newPage();
    const erros = [];
    page.on('pageerror', (e) => erros.push(e));
    await page.goto(BASE, { waitUntil: 'load' });
    await page.waitForFunction(() => !document.getElementById('telaPainel').hidden, null, { timeout: 15000 });
    const paginas = await page.evaluate(() => Object.keys(PAGINAS));
    for (const p of listaDeEstados(paginas, l === 'pt' && v.nome === 'computador')) {
      await abrirTela(page, p);
      await page.waitForTimeout(120);
      const r = await page.evaluate(({ traduzidas, lingua, letra }) => {
        // Letra grande: o painel mede em px, então multiplica o tamanho calculado de cada elemento (pelo CSSOM; o CSP só barra style= no HTML).
        if (letra !== 1) {
          // Sempre a partir do tamanho original: ao trocar de aba a página é a mesma, e sem soltar o valor anterior a letra se multiplicaria a cada aba.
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
          if (!nomeDe(el)) semNome.push(el.outerHTML.slice(0, 90));
        }
        const semAlt = [...document.querySelectorAll('img')].filter((i) => visivel(i) && !i.hasAttribute('alt')).map((i) => i.src.slice(-40));
        // clientWidth, não innerWidth: no celular o Chrome alarga a janela junto com a página e a diferença dava 0 (22/12/2026).
        const tela = document.documentElement.clientWidth;
        const largura = document.documentElement.scrollWidth - tela;
        // Quem passa da largura: o elemento mais de dentro que sai pela direita (ou esquerda, no árabe).
        const culpados = largura > 1 ? [...document.querySelectorAll('body *')].filter((el) => {
          if (!visivel(el)) return false;
          const b = el.getBoundingClientRect();
          const fora = (x) => x.right > tela + 1 || x.left < -1;
          return fora(b) && ![...el.children].some((c) => visivel(c) && fora(c.getBoundingClientRect()));
        }).slice(0, 3).map((el) => el.tagName.toLowerCase() + (el.id ? '#' + el.id : '') + (el.className && typeof el.className === 'string' ? '.' + el.className.split(' ')[0] : '') + ' "' + (el.textContent || '').trim().slice(0, 40) + '"') : [];
        const sobra = [];
        if (lingua !== 'pt') {
          const set = new Set(traduzidas);
          const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
          for (let n; (n = w.nextNode());) {
            const t = n.nodeValue.replace(/\s+/g, ' ').trim();
            if (t && set.has(t) && n.parentElement && visivel(n.parentElement) && !n.parentElement.closest('textarea, pre, [contenteditable]')) sobra.push(t);
          }
        }
        // Texto cortado com "…" (ou escondido pelo overflow numa linha só): a frase não cabe na caixa.
        const cortados = [];
        for (const el of document.querySelectorAll('body *')) {
          if (!visivel(el) || el.closest('textarea, pre, [contenteditable], input, select')) continue;
          // O texto pode estar no próprio elemento ou em filhos em linha (<b>, <mark>, <span>); filho em bloco tem a sua vez.
          if (!el.textContent.trim() || [...el.children].some((c) => getComputedStyle(c).display !== 'inline')) continue;
          const s = getComputedStyle(el);
          if (s.clip !== 'auto' || s.position === 'absolute' && el.getBoundingClientRect().width <= 2) continue;   // só para leitor de tela
          const corta = s.textOverflow === 'ellipsis' || (s.whiteSpace === 'nowrap' && /hidden|clip/.test(s.overflowX));
          if (corta && el.scrollWidth > el.clientWidth + 1) cortados.push(el.tagName.toLowerCase() + (typeof el.className === 'string' && el.className ? '.' + el.className.split(' ')[0] : '') + ' ' + el.textContent.trim().slice(0, 50));
          // Na vertical: caixa que esconde o que passa da altura (altura fixa ou line-clamp) e o texto não cabe.
          else if (/hidden|clip/.test(s.overflowY) && el.scrollHeight > el.clientHeight + 2) cortados.push('↕ ' + el.textContent.trim().slice(0, 48));
        }
        return { semNome, semAlt, largura, culpados, sobra, cortados, lang: document.documentElement.lang, dir: document.documentElement.dir };
      }, { traduzidas: [...chaves], lingua: l, letra: LETRA });
      conferidas++;
      const onde = `${l}/${v.nome}/${p}`;
      // O painel acerta os nomes repetidos 150 ms depois de desenhar; aqui força na hora (sem esperar, o CI não estoura o tempo).
      await page.evaluate(() => (typeof desambiguarNomes === 'function') && desambiguarNomes());
      const leitor = await page.evaluate(auditarLeitor);
      if (leitor.semPapel.length) falhas.push(`${onde}: SEM PAPEL (clica, mas não é botão nem link): ${leitor.semPapel.slice(0, 3).join(' | ')}`);
      if (leitor.soSimbolo.length) falhas.push(`${onde}: NOME SÓ SÍMBOLO: ${leitor.soSimbolo.slice(0, 3).join(' | ')}`);
      if (leitor.repetido.length) falhas.push(`${onde}: NOME REPETIDO sem contexto: ${leitor.repetido.slice(0, 3).join(' | ')}`);
      if (r.largura > 1) falhas.push(`${onde}: rolagem para o lado (${r.largura}px a mais): ${r.culpados.join(' | ')}`);
      if (r.semNome.length) falhas.push(`${onde}: sem nome acessível: ${r.semNome.slice(0, 3).join(' | ')}`);
      if (r.semAlt.length) falhas.push(`${onde}: imagem sem alt: ${r.semAlt.slice(0, 3).join(' | ')}`);
      if (r.cortados.length) falhas.push(`${onde}: texto cortado: ${[...new Set(r.cortados)].slice(0, 4).join(' | ')}`);
      if (r.sobra.length) falhas.push(`${onde}: ficou em português: ${[...new Set(r.sobra)].slice(0, 3).join(' | ')}`);
      if (l !== 'pt' && r.lang !== l) falhas.push(`${onde}: lang="${r.lang}"`);
      if ((l === 'ar') !== (r.dir === 'rtl')) falhas.push(`${onde}: dir="${r.dir}"`);
      await fecharTela(page, p);
    }
    // As três páginas soltas que o painel serve (Sofy, 09/12/2026): certificado, "a TV não respondeu" e arquivos pela rede.
    for (const arq of ['certificado.html', 'offline.html', 'unidade.html']) {
      await page.goto(BASE + arq, { waitUntil: 'load' });
      await page.waitForTimeout(150);
      const onde = `${l}/${v.nome}/${arq}`;
      const r = await page.evaluate(() => {
        const visivel = (el) => { const s = getComputedStyle(el); const b = el.getBoundingClientRect();
          return s.display !== 'none' && s.visibility !== 'hidden' && b.width > 0 && b.height > 0; };
        const nome = (el) => (el.getAttribute('aria-label') || el.getAttribute('title') || el.textContent || '').trim();
        return {
          semNome: [...document.querySelectorAll('a[href], button, input, select, textarea, summary')].filter((e) => visivel(e) && !nome(e)).map((e) => e.outerHTML.slice(0, 80)),
          semAlt: [...document.querySelectorAll('img')].filter((i) => visivel(i) && !i.hasAttribute('alt')).map((i) => i.src.slice(-40)),
          titulo: document.title.trim(), h1: document.querySelectorAll('h1').length, principal: document.querySelectorAll('main, [role=main], section.entrar').length,
          largura: document.documentElement.scrollWidth - document.documentElement.clientWidth, lang: document.documentElement.lang, dir: document.documentElement.dir };
      });
      conferidas++;
      const leitor = await page.evaluate(auditarLeitor);
      if (leitor.semPapel.length) falhas.push(`${onde}: SEM PAPEL: ${leitor.semPapel.slice(0, 3).join(' | ')}`);
      if (leitor.soSimbolo.length) falhas.push(`${onde}: NOME SÓ SÍMBOLO: ${leitor.soSimbolo.slice(0, 3).join(' | ')}`);
      if (leitor.repetido.length) falhas.push(`${onde}: NOME REPETIDO sem contexto: ${leitor.repetido.slice(0, 3).join(' | ')}`);
      if (r.semNome.length) falhas.push(`${onde}: sem nome acessível: ${r.semNome.slice(0, 3).join(' | ')}`);
      if (r.semAlt.length) falhas.push(`${onde}: imagem sem alt: ${r.semAlt.slice(0, 3).join(' | ')}`);
      if (!r.titulo) falhas.push(`${onde}: sem <title>`);
      if (r.h1 !== 1) falhas.push(`${onde}: ${r.h1} títulos principais (h1), deve ser 1`);
      if (!r.principal) falhas.push(`${onde}: sem região principal (main)`);
      if (r.largura > 1) falhas.push(`${onde}: rolagem para o lado (${r.largura}px a mais)`);
      if (l !== 'pt' && r.lang !== l) falhas.push(`${onde}: lang="${r.lang}"`);
      if ((l === 'ar') !== (r.dir === 'rtl')) falhas.push(`${onde}: dir="${r.dir}"`);
    }
    for (const e of erros) {
      if (/SyntaxError|ReferenceError|TypeError|RangeError/.test(e.name + e.message)) falhas.push(`${l}/${v.nome}: erro de script: ${e.name}: ${e.message}`);
      else avisos.add(`${e.name}: ${e.message}`.slice(0, 160));
    }
    await ctx.close();
  }
}
await navegador.close();
servidor.close();

const linhas = [`## Painel no navegador`, '', `${conferidas} páginas conferidas (${LINGUAS.length} línguas × computador e celular).`, ''];
if (falhas.length) linhas.push(`### ${falhas.length} problema(s)`, '', ...falhas.slice(0, 200).map((f) => '- ' + f), '');
else linhas.push('Nenhum problema.', '');
if (avisos.size) linhas.push('### Avisos (só erros que não são de script; TypeError/RangeError reprovam desde que a TV de mentira tem /api/sofy)', '', ...[...avisos].slice(0, 30).map((a) => '- ' + a));
const relatorio = linhas.join('\n');
console.log(relatorio);
if (process.env.GITHUB_STEP_SUMMARY) fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, relatorio + '\n');
// Medidas (Sofy, 04/12/2026, ~30 s): contraste, foco invisível com Tab e alvo < 24 px no celular reprovam também.
import { spawnSync } from 'node:child_process';
// Conferência filha que morre por sinal ou estoura o maxBuffer volta com status null: conta como falha (24/12/2026; antes
// "null" passava como se tivesse dado certo).
const falhou = (r) => r.status !== 0;
const SAIDA_GRANDE = { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 };
// --sem-extras (24/12/2026, painel.yml): só as páginas e as medidas. A TV caindo, a letra a 130% e o site rodam em outro
// job, em paralelo; o job único levava ~14,5 min. Sem a opção roda tudo, como sempre.
const EXTRAS = LETRA === 1 && !arg('--linguas') && !args.includes('--sem-extras');
const medidas = LETRA !== 1 ? { status: 0 } : spawnSync(process.execPath, [path.join(RAIZ, 'scripts/painel-medidas.mjs'), '--reprova', '--saida', path.join(RAIZ, 'app/build/painel-medidas')], SAIDA_GRANDE);
if (falhou(medidas)) console.error(medidas.stderr || medidas.stdout);
// TV falhando no meio do uso (caça 04/12/2026, ~1 min): nenhuma página pode ficar muda depois de um erro.
const semTv = !EXTRAS ? { status: 0, stdout: '' } : spawnSync(process.execPath, [path.join(RAIZ, 'scripts/panel-tv-drops.mjs'), ...(chrome ? ['--chrome', chrome] : [])], SAIDA_GRANDE);
console.log(semTv.stdout);
if (falhou(semTv)) console.error(semTv.stderr);
// Letra grande (Sofy, 09/12/2026): a mesma conferência com o texto a 130%, em línguas de palavras longas (de, ru, cs), pt, en e árabe.
let letraStatus = 0;
if (EXTRAS) {
  const g = spawnSync(process.execPath, [fileURLToPath(import.meta.url), '--letra', '1.3', '--linguas', 'pt,en,de,ru,cs,ar'], SAIDA_GRANDE);
  letraStatus = falhou(g) ? 1 : 0;
  if (letraStatus) console.error('### Letra a 130%\n' + (g.stdout || g.stderr));
}
// Site sofaly.tv (Sofy, 09/12/2026): textos sem tradução, controles sem nome, letra a 130%; o job do painel já roda em site/** e website/**.
let siteStatus = 0;
if (EXTRAS) {
  const g = spawnSync(process.execPath, [path.join(RAIZ, 'scripts/site-navegador.mjs')], SAIDA_GRANDE);
  siteStatus = falhou(g) ? 1 : 0;
  if (siteStatus) console.error('### Site\n' + (g.stdout || g.stderr));
}
process.exit(falhas.length || falhou(medidas) || falhou(semTv) || letraStatus || siteStatus ? 1 : 0);
