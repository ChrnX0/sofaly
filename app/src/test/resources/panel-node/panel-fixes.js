// Funções do app.js rodando de verdade no Node (03/12/2026, roteiro da Sala: itens 279, 300, 342, 343/377 e 379), com
// um DOM de mentira do tamanho do que elas usam e relógio de mentira. Cada cenário tira só as funções que precisa do
// app.js (pelo nome, com as chaves equilibradas) e devolve um JSON com o que se viu.
// Uso: node panel-fixes.js <pasta do painel> <cenário>
'use strict';
const vm = require('vm'), fs = require('fs'), path = require('path');
const [pasta, cenario] = process.argv.slice(2);
const fonteApp = fs.readFileSync(path.join(pasta, 'app.js'), 'utf8');
const fonte = fonteApp;

/** Texto de "function nome(...) {...}" (ou async) no app.js (ou em [texto]), do começo da linha até a chave que fecha. */
function funcao(nome, fonte = fonteApp) {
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
/** Funções de outro script do painel (extras.js, ideias.js...), pelo nome. Faltando uma, o cenário falha (é o teste). */
const funcoesDe = (arquivo, ...nomes) => {
  const texto = fs.readFileSync(path.join(pasta, arquivo), 'utf8');
  return nomes.map((n) => funcao(n, texto)).join('\n');
};
/** As que existirem (uma correção pode trazer funções novas; sem elas o cenário roda o código antigo). */
const funcoes = (...nomes) => nomes.filter((n) => new RegExp('(?:^|\\n)(?:async\\s+)?function\\s+' + n + '\\s*\\(').test(fonte))
  .map((n) => funcao(n)).join('\n');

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
    faltaLista: (r, ...campos) => !r || campos.some((c) => !Array.isArray(r[c])),
    RESPOSTA_INCOMPLETA: () => new TypeError('resposta sem os campos esperados'),
    TypeError,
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
    PrecisaPin, confirmar: async () => null, desenharConfig: () => {}, estadoConfig: null, voltarAtalho: () => {},   // shortcuts.js
    aviso: (t, tipo) => avisos.push([t, tipo]),
  });
  const telaInicial = $('abaTelainicial'); telaInicial.classList.add('painel-aba'); telaInicial.hidden = true;
  dentro('statusConfig', 'abaTelainicial');
  rodar(ctx, funcoes('erroDeConfig', 'gravarConfig'));
  const ok = await ctx.gravarConfig({ campo: 'parental', valor: true }, 'Controle parental ligado.');
  return { ok, avisos, statusConfig: $('statusConfig').textContent };
};

// ---------- caça 03/12/2026: a visita não vê a tela da TV, então a página não pede a foto a cada 2 s ----------
// Antes: GET /api/tela/foto a cada 2 s, sempre recusado, e "seu acesso a esta TV não inclui isto" no lugar da tela.
for (const papel of ['convidado', 'familia', 'dono']) {
  cenarios['foto-' + papel] = async () => {
    const pedidos = [];
    document.body.dataset.papel = papel;
    document.visibilityState = 'visible';
    $('abaControle').hidden = false; $('telaPainel').hidden = false; $('videoControle').hidden = true;
    const ctx = contexto({
      fetch: async (url) => { pedidos.push(url); return { ok: true, status: 200, blob: async () => ({}), json: async () => ({}) }; },
      URL: { createObjectURL: () => 'blob:foto', revokeObjectURL: () => {} },
      localPainel: () => 'pt-BR', mostrarEntrar: () => {}, erroAmigavel: (s, e) => e || String(s),
    });
    rodar(ctx, 'let fotoTimer = null, fotoUrl = null, fotoPedindo = false, fotoRapidaAte = 0;\n' +
      funcoes('prazo', 'pararFoto', 'veATela', 'atualizarFoto'));
    await ctx.atualizarFoto();
    await andar(5000);
    return { pedidos: pedidos.length, semFoto: $('semFoto').textContent, pendentes: timers.length };
  };
}

// ---------- caça 03/12/2026: diário de DNS de outro dia (a TV guarda 7; o painel só pedia o de hoje) ----------
cenarios['diario-dias'] = async () => {
  const pedidos = [];
  const LINHAS = { '2026-12-03': [{ vezes: 3, nome: 'hoje.com', app: 'Navegador' }], '2026-12-02': [{ vezes: 7, nome: 'ontem.com', app: 'Jogo' }] };
  class PrecisaPin extends Error {}
  let elevada = false, pins = 0;
  const ctx = contexto({
    PrecisaPin, localPainel: () => 'pt-BR',
    comPin: async (t, x, b, f) => { pins++; elevada = true; return f(); },
    chamar: async (m, rota) => {
      pedidos.push(rota);
      if (!elevada) throw new PrecisaPin('confirme o PIN');
      const dia = (/[?&]dia=([0-9-]+)/.exec(rota) || [])[1] || '2026-12-03';
      return { dia, dias: ['2026-11-30', '2026-12-02', '2026-12-03'], erro: '', linhas: LINHAS[dia] || [] };
    },
  });
  rodar(ctx, funcoesDe('extras.js', 'rotuloDiaDiario', 'desenharDiasDiario', 'verDiarioDns'));
  await ctx.verDiarioDns();
  const sel = $('diaDiarioDns');
  const opcoes = sel.filhos.map((o) => o.value);
  const depoisDeHoje = { valor: sel.value, visivel: !sel.hidden, saida: $('saidaExtras').textContent };
  await ctx.verDiarioDns('2026-12-02');
  const ontem = $('saidaExtras').textContent;
  await ctx.verDiarioDns('2026-11-30');
  return { opcoes, depoisDeHoje, ontem, vazio: $('saidaExtras').textContent, pedidos, pins, valorFinal: sel.value,
    rotulo: sel.filhos[0] && sel.filhos[0].textContent };
};

// ---------- caça 03/12/2026: receitas prontas ("Para quem é esta TV?") no painel ----------
cenarios['receitas'] = async () => {
  const chamadas = [], confirmacoes = [];
  class PrecisaPin extends Error {}
  const R = (ativa) => ({ ativa, desfazer: ativa ? ['Tela fácil: desligado'] : [], receitas: [
    { id: 'VO', nome: 'TV da vó', texto: 'Cartões grandes.', muda: ['Tela fácil: ligado', 'Tamanho do texto: 120%'], avisos: ['PRENDE'], pedePin: false },
    { id: 'CRIANCAS', nome: 'TV das crianças', texto: 'Só infantil.', muda: ['Modo infantil: ligado'], avisos: ['SEM_PIN', 'PLANO'], pedePin: false },
    { id: 'GAMER', nome: 'TV do gamer', texto: 'Jogos.', muda: [], avisos: [], pedePin: false },
    { id: 'ALUGUEL', nome: 'TV de aluguel', texto: 'Hóspede.', muda: ['Modo infantil: desligado'], avisos: [], pedePin: true },
  ] });
  let falharComPin = false;
  const ctx = contexto({
    PrecisaPin,
    ideias: async (m, rota, corpo) => {
      chamadas.push([m, rota, corpo || null]);
      if (falharComPin) throw new PrecisaPin('faça na TV: pede o PIN');
      return R(m === 'POST' && rota === 'receitas/aplicar' ? corpo.receita : null);
    },
    // O quadro do app.js: roda a ação; erro comum fica no quadro (e PrecisaPin pediria o PIN de novo, em laço).
    confirmar: async (titulo, texto, ok, fazer) => {
      const c = { titulo, texto, ok };
      confirmacoes.push(c);
      try { return await fazer(); } catch (e) { c.erro = e.message; c.pin = e instanceof PrecisaPin; return null; }
    },
  });
  rodar(ctx, funcoes('novoPedido') + '\n' + funcoesDe('ideias.js', 'el', 'botao', 'textoAvisoReceita', 'semPinNaTv', 'desenharReceitas', 'aplicarReceita', 'desfazerReceita'));
  ctx.desenharReceitas(R(null));
  const textos = (e) => (typeof e === 'string' ? [e] : [e.textContent, ...e.filhos.flatMap(textos)]).filter(Boolean);
  const cartoes = () => $('listaReceitas').filhos;
  const botaoAplicar = (c) => c.filhos.find((x) => x.tagName === 'BUTTON');
  const antes = cartoes().map((c) => ({ textos: textos(c), desativado: botaoAplicar(c).disabled }));
  const desfazerAntes = $('btnDesfazerReceita').hidden;
  await botaoAplicar(cartoes()[0]).ouvintes.click[0]();
  const depois = { textos: cartoes().map(textos), desfazerOculto: $('btnDesfazerReceita').hidden, status: $('statusReceitas').textContent };
  await ctx.desfazerReceita();
  const desfeito = $('statusReceitas').textContent;
  falharComPin = true;
  await botaoAplicar(cartoes()[1]).ouvintes.click[0]();
  return { antes, desfazerAntes, depois, desfeito, chamadas, confirmacoes };
};

(async () => {
  const f = cenarios[cenario];
  if (!f) throw new Error('cenário desconhecido: ' + cenario);
  process.stdout.write(JSON.stringify(await f()));
})().catch((e) => { console.error(e.stack || e); process.exit(1); });
