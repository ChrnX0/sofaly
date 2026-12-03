// Onde cada recado aparece (03/12/2026, itens 300 e 342 do roteiro): um controle de uma página que escreve num
// "status" de OUTRA página (o cartão do clima escrevia em #statusControle, o PIN do painel em #statusConfig, que vive na
// Tela inicial) não mostra nada: a outra página está escondida. Este roteiro lê o index.html (página e cartão de cada
// id) e os scripts do painel; em cada "$('X').addEventListener(...)" acha os mostrar($('Y'), ...) e
// $('Y').textContent = ... e devolve os pares em que Y não está na mesma página que X.
// Uso: node status-places.js <pasta do painel>   Saída: JSON [{ arquivo, linha, controle, status, pagina, paginaStatus }]
'use strict';
const fs = require('fs'), path = require('path');
const pasta = process.argv[2];
const html = fs.readFileSync(path.join(pasta, 'index.html'), 'utf8');

// ---- index.html: página (section.painel-aba) e cartão (.cartao) de cada id ----
const VAZIOS = new Set(['area', 'base', 'br', 'col', 'embed', 'hr', 'img', 'input', 'link', 'meta', 'source', 'track', 'wbr']);
const lugar = {};   // id -> { pagina, cartao }
const pilha = [];
const re = /<!--[\s\S]*?-->|<(script|style)\b[^>]*>[\s\S]*?<\/\1>|<(\/?)([a-zA-Z][a-zA-Z0-9-]*)((?:[^>"']|"[^"]*"|'[^']*')*)>/g;
let m;
while ((m = re.exec(html))) {
  if (!m[3]) continue;
  const fecha = m[2] === '/', tag = m[3].toLowerCase(), attrs = m[4] || '';
  if (fecha) {
    const i = pilha.map((e) => e.tag).lastIndexOf(tag);
    if (i >= 0) pilha.length = i;
    continue;
  }
  const id = (/\bid="([^"]+)"/.exec(attrs) || [])[1];
  const classe = (/\bclass="([^"]*)"/.exec(attrs) || [])[1] || '';
  const no = { tag, id, classes: classe.split(/\s+/) };
  if (id) {
    const anc = [...pilha, no];
    const pag = [...anc].reverse().find((e) => e.classes.includes('painel-aba'));
    const car = [...anc].reverse().find((e) => e.classes.includes('cartao'));
    lugar[id] = { pagina: pag ? pag.id : null, cartao: car ? car.id : null };
  }
  if (!VAZIOS.has(tag) && !/\/\s*$/.test(attrs)) pilha.push(no);
}

// ---- scripts: corpo de cada addEventListener, com parênteses equilibrados (pula textos e comentários) ----
function fimDoParentese(src, i) {   // src[i] === '(' ; devolve o índice do ')' que fecha
  let n = 0;
  for (; i < src.length; i++) {
    const c = src[i];
    if (c === '/' && src[i + 1] === '/') { i = src.indexOf('\n', i); if (i < 0) return src.length; continue; }
    if (c === '/' && src[i + 1] === '*') { i = src.indexOf('*/', i + 2) + 1; continue; }
    if (c === '"' || c === "'" || c === '`') {
      for (i++; i < src.length && src[i] !== c; i++) if (src[i] === '\\') i++;
      continue;
    }
    if (c === '(') n++;
    else if (c === ')' && --n === 0) return i;
  }
  return src.length;
}

// mostrar($('Y'), '') só esconde (não é recado), e por isso não conta.
const ESCRITA = /mostrar\(\$\('([A-Za-z0-9_]+)'\),(?!\s*''\s*\))|\$\('([A-Za-z0-9_]+)'\)\.textContent\s*=(?!=)/g;
function escritas(corpo) {
  const r = [];
  let w;
  for (const re = new RegExp(ESCRITA); (w = re.exec(corpo));) r.push({ status: w[1] || w[2], pos: w.index });
  return r;
}

const arquivos = fs.readdirSync(pasta).filter((f) => f.endsWith('.js') && !f.startsWith('i18n') && f !== 'sw.js')
  .map((arquivo) => ({ arquivo, src: fs.readFileSync(path.join(pasta, arquivo), 'utf8') }));

// Um nível de chamada: função com nome que escreve num status (gravarConfig -> #statusConfig) vale para quem a chama.
// As carregar* ficam de fora: redesenham o estado da página dela (carregarChaves enche Avançado), não respondem a quem chamou.
const deFuncao = new Map();   // nome -> [status]
for (const { src } of arquivos) {
  const def = /(?:^|\n)(?:async\s+)?function\s+([A-Za-z0-9_]+)\s*\(/g;
  let d;
  while ((d = def.exec(src))) {
    const abre = src.indexOf('{', fimDoParentese(src, d.index + d[0].length - 1));
    // corpo: do "{" até o "}" equilibrado (o mesmo contador, trocando os sinais)
    let n = 0, i = abre;
    for (; i < src.length; i++) { if (src[i] === '{') n++; else if (src[i] === '}' && --n === 0) break; }
    const lista = escritas(src.slice(abre, i)).map((e) => e.status);
    if (lista.length && !d[1].startsWith('carregar')) deFuncao.set(d[1], [...new Set(lista)]);
  }
}

const achados = [];
function julgar(arquivo, src, pos, controle, status, via) {
  const a = lugar[controle], b = lugar[status];
  if (!a || !b || !a.pagina || !b.pagina) return;   // criado pelo script ou fora das páginas (modal, faixa): não se julga
  if (a.pagina !== b.pagina) {
    const linha = src.slice(0, pos).split('\n').length;
    achados.push({ arquivo, linha, controle, status, pagina: a.pagina, paginaStatus: b.pagina, ...(via ? { via } : {}) });
  }
}
for (const { arquivo, src } of arquivos) {
  const ouvinte = /\$\('([A-Za-z0-9_]+)'\)\.addEventListener\(/g;
  let o;
  while ((o = ouvinte.exec(src))) {
    const controle = o[1];
    const ini = o.index + o[0].length - 1;
    const corpo = src.slice(ini, fimDoParentese(src, ini) + 1);
    for (const e of escritas(corpo)) julgar(arquivo, src, ini + e.pos, controle, e.status);
    const chamada = /\b([A-Za-z0-9_]+)\(/g;
    let c;
    while ((c = chamada.exec(corpo)))
      for (const status of deFuncao.get(c[1]) || []) julgar(arquivo, src, ini + c.index, controle, status, c[1]);
  }
}
process.stdout.write(JSON.stringify(achados));
