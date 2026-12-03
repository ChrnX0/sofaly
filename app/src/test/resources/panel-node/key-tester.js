// Roda o trecho do testador de teclas do extras.js (do comentário "testador de teclas" até a "2ª leva", com o diário de
// DNS) com $, chamar, comPin, mostrar e relógio de mentira, e conta os pedidos de leitura.
// Uso: node key-tester.js <extras.js> <cenário>   cenários: dois-cliques, leitura-falha, diario-durante
// Saída: JSON { leiturasPorVolta: [...], saidas: [...], pendentes: n, saidaFinal (do testador), saidaDiario }
'use strict';
const vm = require('vm'), fs = require('fs');
const [arquivo, cenario] = process.argv.slice(2);
const fonte = fs.readFileSync(arquivo, 'utf8');
const ini = fonte.indexOf('// ---------- testador de teclas');
const fim = fonte.indexOf('// ---------- 2ª leva');
if (ini < 0 || fim < ini) throw new Error('trecho do testador de teclas não encontrado');
const trecho = fonte.slice(ini, fim);

const elementos = {};
const el = (id) => (elementos[id] ||= { id, textContent: '', hidden: false, ouvintes: {},
  addEventListener(tipo, f) { this.ouvintes[tipo] = f; } });
let timers = [], proximoId = 1;
let leituras = 0, falharLeitura = 0;
const saidas = [];
const ctx = {
  $: el,
  mostrar: (e, t) => { e.textContent = t; e.hidden = !t; saidas.push(t); },
  textoErro: (e) => e.message,
  abaAberta: () => true,
  comPin: async (titulo, texto, botao, f) => f(),
  setTimeout: (f) => { const id = proximoId++; timers.push({ id, f }); return id; },
  clearTimeout: (id) => { timers = timers.filter((t) => t.id !== id); },
  chamar: async (metodo, caminho) => {
    if (metodo === 'GET' && caminho === '/api/extras/teclas') {
      leituras++;
      if (falharLeitura > 0) { falharLeitura--; throw new Error('pedido demorou demais'); }
      return { teclas: [{ nome: 'OK', codigo: 23, acao: 'selecionar', remapeada: false, aparelho: 'controle' }] };
    }
    if (metodo === 'GET' && caminho === '/api/extras/diario') return { linhas: [{ vezes: 3, nome: 'exemplo.com', app: 'Navegador' }] };
    return {};
  },
  Date,
};
vm.createContext(ctx);
vm.runInContext(trecho, ctx);
process.on('unhandledRejection', () => {});   // sem a correção, a leitura que falha vira rejeição solta

const esvaziar = () => new Promise((r) => setImmediate(r));
async function volta() {   // um "segundo": roda os timers vencidos e espera as promessas
  const agora = timers; timers = [];
  const antes = leituras;
  for (const t of agora) t.f();
  for (let i = 0; i < 5; i++) await esvaziar();
  return leituras - antes;
}
(async () => {
  const clique = el('btnTeclas').ouvintes.click;
  const porVolta = [];
  if (cenario === 'dois-cliques') {
    clique(); clique();
    for (let i = 0; i < 5; i++) await esvaziar();
    for (let i = 0; i < 3; i++) porVolta.push(await volta());
  } else if (cenario === 'leitura-falha') {
    falharLeitura = 1;
    clique();
    for (let i = 0; i < 5; i++) await esvaziar();
    for (let i = 0; i < 3; i++) porVolta.push(await volta());
  } else if (cenario === 'diario-durante') {
    // Item 400 (Sala, 03/12): com o testador armado, "Ver diário de DNS" mostrava o diário e 1 s depois a volta do
    // testador escrevia por cima (o mesmo <pre>). O diário tem de continuar lá nas voltas seguintes.
    clique();
    for (let i = 0; i < 5; i++) await esvaziar();
    porVolta.push(await volta());
    await el('btnDiarioDns').ouvintes.click();
    for (let i = 0; i < 3; i++) porVolta.push(await volta());
  } else throw new Error('cenário desconhecido: ' + cenario);
  // O testador escreve na saída dele (#saidaTeclas); o diário de DNS, na #saidaExtras.
  process.stdout.write(JSON.stringify({ leiturasPorVolta: porVolta, saidas, pendentes: timers.length,
    saidaFinal: el('saidaTeclas').textContent, saidaDiario: el('saidaExtras').textContent }));
})();
