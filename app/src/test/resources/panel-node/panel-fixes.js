// Funções do app.js rodando de verdade no Node (03/12/2026, roteiro da Sala: itens 279, 300, 342, 343/377 e 379), com
// um DOM de mentira do tamanho do que elas usam e relógio de mentira. Cada cenário tira só as funções que precisa do
// app.js (pelo nome, com as chaves equilibradas) e devolve um JSON com o que se viu.
// Uso: node panel-fixes.js <pasta do painel> <cenário>
'use strict';
const vm = require('vm'), fs = require('fs'), path = require('path');
const [pasta, cenario] = process.argv.slice(2);
const fonte = fs.readFileSync(path.join(pasta, 'app.js'), 'utf8');

/** Texto de "function nome(...) {...}" (ou async) no app.js, do começo da linha até a chave que fecha. */
function funcao(nome) {
  const m = new RegExp('(?:^|\\n)((?:async\\s+)?function\\s+' + nome + '\\s*\\()').exec(fonte);
  if (!m) throw new Error('função não encontrada no app.js: ' + nome);
  const ini = m.index + m[0].length - m[1].length;
  let i = fonte.indexOf(')', ini);
  i = fonte.indexOf('{', i);
  for (let n = 0; i < fonte.length; i++) {
    const c = fonte[i];
    if (c === '"' || c === "'" || c === '`') { for (i++; i < fonte.length && fonte[i] !== c; i++) if (fonte[i] === '\\') i++; continue; }
    if (c === '/' && fonte[i + 1] === '/') { i = fonte.indexOf('\n', i); continue; }
    if (c === '{') n++;
    else if (c === '}' && --n === 0) return fonte.slice(ini, i + 1);
  }
  throw new Error('chave sem fim: ' + nome);
}
/** As que existirem (uma correção pode trazer funções novas; sem elas o cenário roda o código antigo). */
const funcoes = (...nomes) => nomes.filter((n) => new RegExp('(?:^|\\n)(?:async\\s+)?function\\s+' + n + '\\s*\\(').test(fonte))
  .map(funcao).join('\n');

// ---------- relógio de mentira ----------
let agora = 0, timers = [], proximo = 1;
const relogio = {
  setTimeout: (f, ms = 0) => { const id = proximo++; timers.push({ id, f, quando: agora + ms }); return id; },
  clearTimeout: (id) => { timers = timers.filter((t) => t.id !== id); },
  Date: class extends Date { static now() { return agora; } },
};
async function andar(ms) {
  const fim = agora + ms;
  for (;;) {
    timers.sort((a, b) => a.quando - b.quando || a.id - b.id);
    const t = timers[0];
    if (!t || t.quando > fim) break;
    timers.shift();
    agora = t.quando;
    t.f();
    await esvaziar();
  }
  agora = fim;
  await esvaziar();
}
const esvaziar = async () => { for (let i = 0; i < 10; i++) await new Promise((r) => setImmediate(r)); };

// ---------- DOM de mentira ----------
const elementos = {};
function novo(tag, id) {
  const e = {
    tagName: String(tag).toUpperCase(), id: id || '', filhos: [], textContent: '', hidden: false, dataset: {}, attrs: {},
    ouvintes: {}, src: '', value: '', disabled: false, pai: null,
    classes: new Set(),
    get classList() {
      const s = this.classes;
      return { add: (c) => s.add(c), remove: (c) => s.delete(c), contains: (c) => s.has(c), toggle: (c, v) => (v ?? !s.has(c)) ? s.add(c) : s.delete(c) };
    },
    set className(v) { this.classes = new Set(String(v).split(/\s+/).filter(Boolean)); },
    get className() { return [...this.classes].join(' '); },
    append(...n) { for (const x of n) { if (x && typeof x === 'object') x.pai = this; this.filhos.push(x); } },
    appendChild(x) { this.append(x); return x; },
    prepend(...n) { this.filhos.unshift(...n); },
    replaceChildren(...n) { this.filhos = []; this.append(...n); },
    addEventListener(t, f) { (this.ouvintes[t] ||= []).push(f); },
    removeEventListener(t, f) { this.ouvintes[t] = (this.ouvintes[t] || []).filter((g) => g !== f); },
    setAttribute(k, v) { this.attrs[k] = String(v); if (k === 'src') this.src = String(v); },
    getAttribute(k) { return this.attrs[k] ?? null; },
    removeAttribute(k) { delete this.attrs[k]; if (k === 'src') this.src = ''; },
    closest(sel) {
      for (let p = this; p; p = p.pai) {
        if (sel.startsWith('.') && p.classes.has(sel.slice(1))) return p;
        if (sel.startsWith('#') && p.id === sel.slice(1)) return p;
      }
      return null;
    },
    querySelector() { return novo('button'); },
  };
  return e;
}
const $ = (id) => (elementos[id] ||= novo('div', id));
/** Coloca o elemento [id] dentro do [pai] (o closest() sobe por aí). */
function dentro(id, paiId, classe) { const p = $(paiId); if (classe) p.classList.add(classe); $(id).pai = p; return $(id); }
const document = {
  createElement: (t) => novo(t),
  getElementById: $,
  body: novo('body'),
};

function contexto(extra) {
  const ctx = {
    $, document, console, Promise, Math, JSON, String, Number, Object, Array, Map, Set, Error, encodeURIComponent,
    Uint8Array, atob: (b) => Buffer.from(b, 'base64').toString('binary'),
    mostrar: (e, t) => { e.textContent = t; e.hidden = !t; },
    textoErro: (e) => (e && e.message) || String(e),
    ...relogio,
    ...extra,
  };
  ctx.window = ctx.window || ctx;
  vm.createContext(ctx);
  return ctx;
}
function rodar(ctx, codigo) { vm.runInContext(codigo, ctx); return ctx; }

/** Pedido que só responde quando o cenário manda (para cruzar duas chamadas). */
function adiado() { let ok, falha; const p = new Promise((a, b) => { ok = a; falha = b; }); return { p, ok, falha }; }

const contar = (e) => e.filhos.filter((x) => x && typeof x === 'object').length;
const cenarios = {};

// ---------- item 379: duas cargas cruzadas não dobram a lista ----------
// Abrir Sistema duas vezes rápido: as duas limpavam a lista ANTES de esperar a TV e as duas acrescentavam depois.
const CARGAS = {
  carregarCopias: { lista: 'listaCopias', rota: '/api/backup/automaticos', resposta: { copias: [{ nome: 'a-20261201.json', tamanho: 2048 }, { nome: 'a-20261202.json', tamanho: 4096 }] }, extras: ['diaDaCopia'] },
  carregarFotos: { lista: 'gradeFotos', rota: '/api/fotos', resposta: { fotos: [{ nome: 'a.jpg' }, { nome: 'b.jpg' }] } },
  carregarVideos: { lista: 'listaVideos', rota: '/api/videos', resposta: { videos: [{ nome: 'a.mp4', tamanho: 1 }, { nome: 'b.mp4', tamanho: 2 }] } },
  carregarRegistro: { lista: 'listaRegistro', rota: '/api/registro', resposta: { itens: [{ quando: 0, ip: 'x', acao: 'a', resultado: 'ok' }, { quando: 0, ip: 'y', acao: 'b', resultado: 'ok' }] } },
  carregarTv: { lista: 'listaContasTv', rota: '/api/tv/contas', resposta: { contas: [{ id: 1, nome: 'A', tipo: 'm3u', servidor: 's' }, { id: 2, nome: 'B', tipo: 'm3u', servidor: 's' }], maximo: 5 } },
};
for (const [nome, c] of Object.entries(CARGAS)) {
  cenarios['corrida-' + nome] = async () => {
    const pedidos = [];
    const ctx = contexto({
      chamar: (m, rota) => { if (rota !== c.rota) throw new Error('rota ' + rota); const d = adiado(); pedidos.push(d); return d.p; },
      avisarModoEscurece: () => {}, botaoTransmitir: () => novo('button'), tamanhoLegivel: String,
    });
    dentro(c.lista, 'cartaoDaLista', 'cartao');
    rodar(ctx, funcoes('novoPedido', nome, ...(c.extras || [])) + `\nthis.carga = ${nome};`);
    const um = ctx.carga(), dois = ctx.carga();
    await esvaziar();
    // A segunda resposta chega primeiro; a primeira (velha) chega depois e não pode trocar nem somar.
    pedidos[1].ok(c.resposta); await esvaziar();
    const depoisDaNova = contar($(c.lista));
    pedidos[0].ok({ ...c.resposta, [Object.keys(c.resposta)[0]]: c.resposta[Object.keys(c.resposta)[0]].slice(0, 1) });
    await Promise.all([um, dois]); await esvaziar();
    return { depoisDaNova, final: contar($(c.lista)), esperado: c.resposta[Object.keys(c.resposta)[0]].length };
  };
}

// ---------- itens 343 e 377: QR do convite e da chave de recuperação passam pela CSP (img-src 'self' blob:) ----------
const PNG = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1, 2, 3]).toString('base64');
function ctxQr() {
  const criados = [], soltos = [];
  let n = 0;
  const ctx = contexto({
    confirmar: async () => ({ qr: PNG, link: 'https://tv/x', codigo: 'ABCD' }),
    chamar: async () => ({}),
    carregarConvites: () => {}, carregarRecuperacao: () => {},
    Blob: class { constructor(partes, o) { this.partes = partes; this.type = o && o.type; } },
    URL: { createObjectURL: (b) => { criados.push(b); return 'blob:painel/' + (++n); }, revokeObjectURL: (u) => soltos.push(u) },
  });
  return { ctx, criados, soltos };
}
cenarios['qr-convite'] = async () => {
  const { ctx, criados, soltos } = ctxQr();
  rodar(ctx, funcoes('imagemDeBase64', 'soltarImagem', 'criarConvite'));
  await ctx.criarConvite('familia');
  const primeiro = $('qrConvite').src;
  await ctx.criarConvite('convidado');
  const b = criados[0];
  return { primeiro, segundo: $('qrConvite').src, soltos, tipo: b && b.type,
    bytes: b ? Buffer.from(b.partes[0]).toString('base64') : null, png: PNG };
};
cenarios['qr-recuperacao'] = async () => {
  const { ctx, criados, soltos } = ctxQr();
  $('btnApagarRecuperacao').hidden = true;
  // O ouvinte de btnCriarRecuperacao é anônimo: roda o trecho do app.js que o registra.
  const ini = fonte.indexOf("$('btnCriarRecuperacao').addEventListener(");
  const fim = fonte.indexOf('function fecharRecuperacao');
  rodar(ctx, funcoes('imagemDeBase64', 'soltarImagem', 'fecharRecuperacao') + '\n' + fonte.slice(ini, fim));
  await $('btnCriarRecuperacao').ouvintes.click[0]();
  const src = $('qrRecuperacao').src;
  ctx.fecharRecuperacao();
  return { src, depoisDeFechar: $('qrRecuperacao').src, soltos, tipo: criados[0] && criados[0].type };
};

// ---------- item 279: ir para um cartão de outra página e continuar vendo-o enquanto a página se arma ----------
// Página de mentira: o cartão está em [posDoc] px do topo do documento; scrollIntoView põe a janela nele; os
// "carregadores" enchem cartões acima depois (posDoc cresce) e o cartão some da vista se ninguém rolar de novo.
function ctxIrPara() {
  const janela = { scrollY: 0, ouvintes: {},
    addEventListener(t, f) { (this.ouvintes[t] ||= []).push(f); },
    removeEventListener(t, f) { this.ouvintes[t] = (this.ouvintes[t] || []).filter((g) => g !== f); },
    disparar(t) { for (const f of [...(this.ouvintes[t] || [])]) f({ type: t }); },
  };
  const pagina = $('abaSistema'); pagina.classList.add('painel-aba');
  const alvo = dentro('cartaoManutencao', 'abaSistema');
  alvo.posDoc = 800;
  alvo.getBoundingClientRect = () => ({ top: alvo.posDoc - janela.scrollY });
  let rolagens = 0;
  alvo.scrollIntoView = () => { rolagens++; janela.scrollY = alvo.posDoc; };
  const abas = [];
  const ctx = contexto({ window: janela, mudarAba: (n) => abas.push(n) });
  rodar(ctx, funcoes('manterNaVista', 'irPara'));
  return { ctx, janela, alvo, abas, rolagens: () => rolagens };
}
cenarios['irpara-assenta'] = async () => {
  const { ctx, alvo, abas } = ctxIrPara();
  ctx.irPara('sistema.cartaoManutencao');
  await andar(300);
  const topoNoInicio = alvo.getBoundingClientRect().top;
  await andar(300); alvo.posDoc += 360;      // saúde do sistema chegou e encheu o cartão de cima
  await andar(500); alvo.posDoc += 2200;     // diário da TV chegou
  await andar(400);
  const realceNoMeio = alvo.classList.contains('realce');
  await andar(5000);
  return { abas, topoNoInicio, topoFinal: alvo.getBoundingClientRect().top, realceNoMeio, realceNoFim: alvo.classList.contains('realce'),
    pendentes: timers.length };
};
cenarios['irpara-usuario-rola'] = async () => {
  const { ctx, janela, alvo } = ctxIrPara();
  ctx.irPara('sistema.cartaoManutencao');
  await andar(300);
  janela.disparar('wheel');                  // a pessoa rolou: a página é dela
  await andar(200); alvo.posDoc += 500;
  await andar(4000);
  return { topoFinal: alvo.getBoundingClientRect().top, ouvintesSobrando: Object.values(janela.ouvintes).flat().length };
};

// ---------- itens 300 e 342 (e o resto do mesmo jeito): o recado aparece no cartão de quem pediu ----------
cenarios['gravar-config-outra-pagina'] = async () => {
  // A TV recusa a gravação (sem PIN pedido) com a Tela inicial escondida: o erro tem de aparecer onde se vê.
  const avisos = [];
  class PrecisaPin extends Error {}
  const ctx = contexto({
    chamar: async () => { throw new Error('valor inválido'); },
    PrecisaPin, confirmar: async () => null, desenharConfig: () => {}, estadoConfig: null,
    aviso: (t, tipo) => avisos.push([t, tipo]),
  });
  const telaInicial = $('abaTelainicial'); telaInicial.classList.add('painel-aba'); telaInicial.hidden = true;
  dentro('statusConfig', 'abaTelainicial');
  rodar(ctx, funcoes('erroDeConfig', 'gravarConfig'));
  const ok = await ctx.gravarConfig({ campo: 'parental', valor: true }, 'Controle parental ligado.');
  return { ok, avisos, statusConfig: $('statusConfig').textContent };
};

(async () => {
  const f = cenarios[cenario];
  if (!f) throw new Error('cenário desconhecido: ' + cenario);
  process.stdout.write(JSON.stringify(await f()));
})().catch((e) => { console.error(e.stack || e); process.exit(1); });
