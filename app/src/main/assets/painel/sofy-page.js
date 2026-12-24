// Aba Sofy (PR 5 do estudo "painel com a identidade Sofaly", 20/11/2026). Regras do estudo:
//   5. A Sofy aponta o lugar: todo recado leva ao ajuste que explica ou desfaz o que aconteceu.
//   9. A Sofy uma vez por tela: o rosto fica só no alto desta página (com a cara do recado mais sério).
// Mostra os recados de hoje (/api/observer, com as frases na língua do navegador), o porquê de cada um (o que ela fez:
// só anotou, sugere, agiu), os apps congelados em prova com "Desfazer" (descongelar) e as portas para Diário,
// Observador e Confirmações. Não copia nada dessas páginas: só leva até lá (regra 3, "porta, não sala").
// Usa as globais do app.js ($, chamar, aviso, textoErro, listaVazia do ui.js) e Sofy do sofy.js.
// Texto vindo da TV (nome de app, frase do recado) entra por textContent.
'use strict';

/** O que ela fez, por passo do recado (ObserverCore.Step). */
const PASSOS_SOFY = {
  OBSERVED: 'Só anotei.',
  SUGGESTS: 'É uma sugestão: nada mudou.',
  ACTED_REVERSIBLE: 'Agi sozinha, e dá para desfazer.',
  ACTED_FELT: 'Agi sozinha.',
  QUESTION: 'Preciso que você decida.',
  FAILED: 'Tentei e não consegui.',
};

/** Onde mudar ou entender cada tipo de recado (ObserverCore.Kind): página e, quando existe, o bloco. */
const LUGAR_DO_RECADO = {
  NO_INTERNET: 'avancado', SLOW_INTERNET: 'avancado', UNUSUAL_LATENCY: 'avancado',
  WEAK_WIFI: 'avancado.cartaoWiFiDaTV', UNUSUAL_WIFI: 'avancado.cartaoWiFiDaTV',
  LOW_MEMORY: 'sistema.cartaoQuemMaisOcupaMemoria', MEMORY_PRESSURE: 'sistema.cartaoQuemMaisOcupaMemoria',
  UNUSUAL_MEMORY: 'sistema.cartaoQuemMaisOcupaMemoria',
  SLOW_HOME: 'sistema.cartaoSuaSemanaEDesempenho', UNUSUAL_FRAMES: 'sistema.cartaoSuaSemanaEDesempenho',
  LOW_DISK: 'sistema.cartaoStorage',
  FREEZE_UNDONE: 'sistema.cartaoObservador',
};

/** A cara da Sofy pela gravidade (a mesma regra da faixa da Início). */
const CARA_DA_GRAVIDADE = { CRITICAL: 'SURPRISED', WARNING: 'WORRIED', INFO: 'ATTENTIVE' };

function horaCurta(ms) {
  const d = new Date(ms);
  return String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0');
}

function linhaRecado(n) {
  const linha = document.createElement('article');
  linha.className = 'recado sev-' + String(n.severity || 'INFO').toLowerCase();
  const quando = document.createElement('span');
  quando.className = 'quando';
  quando.textContent = horaCurta(n.at);
  const texto = document.createElement('div');
  texto.className = 'recado-texto';
  const t = document.createElement('strong');
  t.textContent = n.title;
  const p = document.createElement('p');
  p.textContent = n.text || '';
  const porque = document.createElement('p');
  porque.className = 'aviso-curto';
  porque.textContent = PASSOS_SOFY[n.step] || '';
  texto.append(t, p, porque);
  // Ideia 50: de onde ela tirou isso (medi agora, o normal da casa, o registro...), já na língua do navegador.
  if (n.evidence) {
    const sei = document.createElement('p');
    sei.className = 'aviso-curto';
    sei.textContent = n.evidence;
    texto.appendChild(sei);
  }
  linha.append(quando, texto);
  const lugar = LUGAR_DO_RECADO[n.kind];
  if (lugar) {
    const ir = document.createElement('button');
    ir.type = 'button';
    ir.className = 'link';
    ir.dataset.ir = lugar;
    ir.textContent = 'Ver onde →';
    linha.appendChild(ir);
  }
  return linha;
}

function linhaProva(t, nomes) {
  const linha = document.createElement('div');
  linha.className = 'linha-registro prova';
  const nome = document.createElement('span');
  nome.className = 'nome';
  nome.textContent = nomes[t.pkg] || t.pkg;
  const quando = document.createElement('span');
  quando.className = 'aviso-curto';
  quando.textContent = horaCurta(t.at);
  const b = document.createElement('button');
  b.type = 'button';
  b.className = 'botao-secundario';
  b.textContent = 'Desfazer';
  b.addEventListener('click', async () => {
    b.disabled = true;
    try {
      await chamar('POST', '/api/apps/' + encodeURIComponent(t.pkg) + '/descongelar', {});
      aviso('Descongelado.', 'ok');
      carregarSofy();
    } catch (e) { aviso(textoErro(e), 'erro'); b.disabled = false; }
  });
  linha.append(nome, quando, b);
  return linha;
}

async function carregarSofy() {
  const lista = $('listaRecados');
  let r;
  try { r = await chamar('GET', '/api/observer?lang=' + encodeURIComponent(document.documentElement.lang || 'pt')); }
  catch (e) { lista.replaceChildren(Object.assign(document.createElement('p'), { className: 'aviso', textContent: textoErro(e) })); return; }
  carregarEstadoDasPortas(r);   // em paralelo: não segura os recados
  const agora = Date.now();
  const notas = (r.notes || []).filter((n) => n.title && (!n.expiresAt || n.expiresAt > agora)).sort((a, b) => b.at - a.at);
  contarRecados(notas.length);
  const pior = ['CRITICAL', 'WARNING', 'INFO'].find((s) => notas.some((n) => n.severity === s));

  lista.replaceChildren(...notas.map(linhaRecado));
  if (!notas.length) lista.appendChild(Object.assign(document.createElement('p'), { className: 'aviso', textContent: 'Nada fora do normal hoje.' }));

  // Ideia 49: o que ela fez hoje (título e linhas vêm prontos da TV, na língua pedida).
  const hoje = r.today_lines || [];
  $('cartaoSofyHoje').hidden = !hoje.length;
  if (hoje.length) {
    $('tituloSofyHoje').textContent = r.today_title || '';
    $('listaSofyHoje').replaceChildren(...hoje.map((l) => Object.assign(document.createElement('li'), { textContent: l })));
  }

  // Congelados em prova: a TV confere em 10 min se algo parou; enquanto isso, a pessoa pode desfazer.
  const provas = r.trials || [];
  $('cartaoEmProva').hidden = !provas.length;
  if (provas.length) {
    // O nome do app: da lista dos Apps (pede uma vez se a página Apps ainda não abriu).
    if (typeof apps !== 'undefined' && !apps.length) { try { apps = (await chamar('GET', '/api/apps')).apps || []; } catch (e) { /* fica o pacote */ } }
    const nomes = {};
    for (const a of (typeof apps !== 'undefined' ? apps : [])) nomes[a.pacote] = a.nome;
    $('listaProvas').replaceChildren(...provas.map((t) => linhaProva(t, nomes)));
  }
  // O rosto vem por último e sem esperar: se /api/sofy demorar, recados, "Hoje" e provas já estão na tela.
  desenharRostoSofy(pior);
}

/** O rosto da Sofy: a cara do recado mais sério de agora; sem recado, contente. Não segura nada da página (defeito 678:
 *  antes os recados esperavam o /api/sofy e ficavam em "Lendo…" até ele responder ou estourar o tempo). */
async function desenharRostoSofy(pior) {
  const lugar = $('sofyAbaRosto');
  if (typeof Sofy === 'undefined' || !lugar) return;
  try {
    await Sofy.carregar();
    lugar.hidden = false;
    const expr = pior ? CARA_DA_GRAVIDADE[pior] : 'HAPPY';
    let svg = lugar.querySelector('svg');
    if (!svg) { svg = Sofy.criar(expr, { tamanho: 72 }); svg.setAttribute('aria-hidden', 'true'); lugar.appendChild(svg); Sofy.tocar(svg, expr); }
    else if (svg._sofy.expr !== expr) Sofy.tocar(svg, expr);
  } catch (e) { lugar.hidden = true; }   // versão sem a Sofy desenhada: a página segue sem o rosto
}

/** O estado de agora de cada porta (v10): lê o que a TV já tem e escreve com os textos que o painel já traduz.
 *  Por quê: a porta só dizia para onde ia; agora diz o que há lá dentro, e a pessoa decide se vale abrir (Hick, Von Restorff).
 *  Cada parte vai num nó próprio: o i18n traduz texto inteiro de um nó, então rótulo e separador não se misturam.
 *  Sem resposta da TV a porta fica sem estado (some pelo :empty), nunca com texto de erro. */
function estadoDaPorta(id, partes, nivel) {
  const el = $(id);
  if (!el) return;
  el.className = 'porta-estado' + (nivel ? ' ' + nivel : '');
  el.replaceChildren();
  partes.forEach((t, i) => {
    if (i) el.append(' · ');
    const n = document.createElement('span'); n.textContent = t; el.append(n);
  });
}

async function carregarEstadoDasPortas(observador) {
  // Observador: os achados de agora (os mesmos nomes do cartão dele); sem achado, "Tudo normal agora.".
  const achados = (observador && observador.now) || [];
  const nomes = typeof ACHADOS_OBSERVADOR !== 'undefined' ? ACHADOS_OBSERVADOR : {};
  if (observador) estadoDaPorta('estadoPortaObservador', achados.length ? achados.map((f) => nomes[f.kind] || f.kind) : ['Tudo normal agora.'], achados.length ? 'atencao' : 'ok');
  // Diário: a última coisa que mexeu na TV (hora + ação, como o diário mostra).
  try {
    const d = await chamar('GET', '/api/extras/diario-tv');
    const itens = (d.itens || []).slice().sort((a, b) => new Date(b.quando) - new Date(a.quando));
    desenharDiarioRecente(itens);
    if (!itens.length) estadoDaPorta('estadoPortaDiario', ['Nada no diário ainda.'], '');
    else {
      const quando = new Date(itens[0].quando).toLocaleString(localPainel(), { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' });
      estadoDaPorta('estadoPortaDiario', [quando, itens[0].acao], 'ok');
    }
  } catch (e) { estadoDaPorta('estadoPortaDiario', [], ''); }
  // Confirmações: "Liberar tudo" ligado, ou os jeitos que as ações têm hoje (sem repetir).
  try {
    const c = (await chamar('GET', '/api/config')).confirmacoes;
    if (c.liberarTudo) estadoDaPorta('estadoPortaConfirmacoes', ['Liberar tudo ligado.'], 'atencao');
    else {
      const nomeDoModo = {};
      for (const a of c.acoes) for (const m of a.modos) nomeDoModo[m.valor] = m.nome;
      const usados = [...new Set(c.acoes.map((a) => a.modo))].map((v) => nomeDoModo[v]).filter(Boolean);
      estadoDaPorta('estadoPortaConfirmacoes', usados, usados.length === 1 && c.acoes[0].modo === 'perguntar' ? 'ok' : '');
    }
  } catch (e) { estadoDaPorta('estadoPortaConfirmacoes', [], ''); }
}

/** As últimas entradas do diário, logo abaixo das portas (v12): a tela alta tinha ~400 px vazios; aqui a pessoa vê o que a
 *  TV fez por último sem abrir o diário. Mesma fonte e mesmos textos da porta; sem entrada, o cartão some. */
function desenharDiarioRecente(itens) {
  const cartao = $('cartaoDiarioRecente');
  if (!cartao) return;
  cartao.hidden = !itens.length;
  $('listaDiarioRecente').replaceChildren(...itens.slice(0, 6).map((i) => {
    const li = document.createElement('li');
    const q = document.createElement('time');
    q.textContent = new Date(i.quando).toLocaleString(localPainel(), { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' });
    const a = document.createElement('span'); a.textContent = i.acao;
    li.append(q, a);
    return li;
  }));
}

/** O número ao lado de "Sofy" na barra: quantos recados há agora (some quando não há). */
function contarRecados(n) {
  for (const c of document.querySelectorAll('.conta-sofy')) { c.textContent = String(n); c.hidden = !n; }
  // O leitor de tela lê "Sofy, recados: 3" no botão inteiro; o número solto (aria-hidden no HTML) não é lido duas vezes.
  for (const b of document.querySelectorAll('.aba-sofy')) { if (n) b.setAttribute('aria-label', 'Sofy, recados: ' + n); else b.removeAttribute('aria-label'); }
}

document.addEventListener('aba', () => { if (paginaAtual === 'sofy') carregarSofy(); });
// A contagem da barra vem também da Início, que lê os mesmos recados para a faixa (carregarFaixaSofy no ui.js).
