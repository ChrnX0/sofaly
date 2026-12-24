// Painel no navegador, servido pelo próprio launcher (PainelWeb.kt). Sem framework e sem innerHTML com dados:
// nome de app vem do app (qualquer um pode instalar um app com nome "<script>"), então todo texto entra por
// textContent, que o navegador nunca interpreta como HTML.
'use strict';

const $ = (id) => document.getElementById(id);
let apps = [];

/**
 * Sinal que cancela um pedido depois de `ms` (09/12/2026). Sem ele, um pedido de fundo (foto da tela, poderes, a volta
 * depois do restaurar) ficava pendurado para sempre quando a TV aceitava a conexão e parava de mandar a resposta no
 * meio: a próxima rodada nunca começava, ou os pedidos se acumulavam e ocupavam as poucas conexões do navegador.
 */
function prazo(ms) {
  if (typeof AbortSignal !== 'undefined' && AbortSignal.timeout) return AbortSignal.timeout(ms);
  if (typeof AbortController === 'undefined') return undefined;   // navegador antigo: segue sem prazo, como antes
  const c = new AbortController();
  setTimeout(() => c.abort(), ms);
  return c.signal;
}

// ---------- chamadas ao launcher ----------

/** Erro que pede o PIN de novo (ação sem volta). */
class PrecisaPin extends Error {}

async function chamar(metodo, caminho, corpo, corpoCru) {
  // X-Painel: um site de fora não consegue mandar este cabeçalho (o painel não libera CORS) — barra CSRF.
  const opcoes = { method: metodo, headers: { 'X-Painel': '1' }, credentials: 'same-origin', cache: 'no-store' };
  if (corpoCru !== undefined) {
    opcoes.headers['Content-Type'] = 'application/json';
    opcoes.body = corpoCru;
  } else if (corpo !== undefined) {
    opcoes.headers['Content-Type'] = 'application/json';
    opcoes.body = JSON.stringify(corpo);
  }
  let resp;
  const fim = ocupado();
  // Tempo limite (item 15): sem ele, a barra de carregando girava para sempre quando a TV saía da rede.
  // Leitura: 8 s; ação com corpo (envio, backup): 60 s. Leituras que esperam outro serviço de propósito (o shell
  // religando na Saúde, o Google Drive, o roteador) ganham 45 s (revisor 26/11: acusavam "TV não respondeu").
  const corte = new AbortController();
  const lenta = /^\/api\/(saude|backup\/drive|roteador)/.test(caminho);
  // Pedidos que a TV segura por minutos (24/12/2026): instalar da loja baixa até 300 MB; o "Fazer agora" do backup só diz
  // "ainda rodando" depois de 60 s; restaurar do Drive espera o Google e depois restaura; e o que passa pelas
  // Confirmações espera até 60 s por um OK na TV e SÓ ENTÃO trabalha.
  // Com 60 s o painel desistia antes e dizia que falhou, com a TV ainda fazendo. 290 s: o próprio navegador corta em 300 s.
  const demorada = /^\/api\/(extras\/loja\/instalar|plugins\/instalar|backup\/noturno\/agora|backup\/drive\/restaurar|mcp\/config|apps\/[^/]+\/(desinstalar|parar|limpar|permissao|especial))$/.test(caminho);
  const relogio = setTimeout(() => corte.abort(), demorada ? 290000 : (metodo !== 'GET' ? 60000 : (lenta ? 45000 : 8000)));
  opcoes.signal = corte.signal;
  try {
    resp = await fetch(caminho, opcoes);
    tvRespondeu();
  } catch (e) {
    clearTimeout(relogio);
    fim();
    // Tempo esgotado não é "TV fora": ela pode estar só ocupada. Não conta para a faixa.
    if (e && e.name === 'AbortError') throw new Error('pedido demorou demais');
    tvNaoRespondeu();
    // O navegador só diz "Failed to fetch"/"Load failed": a porta está fechada ou a TV saiu da rede.
    throw new Error('Não consegui falar com a TV. Confira se ela está ligada e se o painel está ligado na TV, em Configurações › Casa e celular.');
  }
  // Uma página HTML no lugar do JSON (roteador ou portal no meio do caminho, caça 04/12/2026): vira o mesmo aviso de
  // resposta inesperada, no status da página, em vez de seguir com {} e quebrar mais adiante.
  if (resp.ok && /text\/html/i.test(resp.headers.get('Content-Type') || '')) {
    fim();
    throw new Error(MSG_RESPOSTA_INESPERADA);
  }
  // O prazo também cobre o CORPO (09/12/2026): a TV que manda o cabeçalho e trava no meio deixava a barra de
  // carregando girando para sempre, porque o relógio era desligado assim que chegava o cabeçalho.
  let dados;
  try {
    dados = (await resp.json()) || {};   // corpo null (TV em outra versão): trata como {}
  } catch (e) {
    if (corte.signal.aborted) { fim(); throw new Error('pedido demorou demais'); }
    dados = {};   // corpo vazio ou que não é JSON
  }
  clearTimeout(relogio);
  fim();
  // 401 em /api/entrar e /api/confirmar é "PIN errado" (a sessão continua), e em /api/convite/entrar é convite
  // inválido ou vencido (ainda não havia sessão); nas outras rotas é sessão expirada.
  if (resp.status === 401 && caminho !== '/api/entrar' && caminho !== '/api/confirmar' && caminho !== '/api/convite/entrar') {
    mostrarEntrar('Sessão expirada: entre de novo.');
    throw new Error('Sessão expirada: entre de novo.');
  }
  if (resp.status === 403 && dados.precisaPin) throw new PrecisaPin(dados.erro);
  if (!resp.ok) { const e = new Error(erroAmigavel(resp.status, dados.erro)); e.dados = dados; e.tecnico = dados.erro; e.status = resp.status; throw e; }
  return dados;
}

/**
 * Faixa "A TV não respondeu" (item 15): aparece na 2ª falha seguida e tenta sozinha a cada 10 s. Qualquer resposta da
 * TV (até 401) prova que ela voltou e esconde a faixa.
 */
let falhasSeguidas = 0;
let relogioSemTv = null;
function tvRespondeu() {
  falhasSeguidas = 0;
  const f = $('faixaSemTv');
  // Leitor de tela: o sumiço é falado (a faixa é role=alert); a volta também, mas só se a faixa chegou a aparecer.
  if (f && !f.hidden) falarNaRegiao('A TV voltou');
  if (f) f.hidden = true;
  clearInterval(relogioSemTv); relogioSemTv = null;
}
function tvNaoRespondeu() {
  if (++falhasSeguidas < 2) return;
  const f = $('faixaSemTv');
  if (f) f.hidden = false;
  if (!relogioSemTv) relogioSemTv = setInterval(tentarTvDeNovo, 10000);
}
async function tentarTvDeNovo() {
  const corte = new AbortController();
  const relogio = setTimeout(() => corte.abort(), 5000);
  try {
    await fetch('/api/estado', { headers: { 'X-Painel': '1' }, credentials: 'same-origin', cache: 'no-store', signal: corte.signal });
    tvRespondeu();
  } catch (e) { /* continua fora do ar */ }
  clearTimeout(relogio);
}
document.addEventListener('DOMContentLoaded', () => {
  const b = $('btnSemTvTentar');
  if (b) b.addEventListener('click', tentarTvDeNovo);
});

/**
 * Barra fina de "carregando" no topo. Só aparece se o pedido passar de 350 ms (pedido rápido não pisca nada).
 * Devolve a função que encerra este pedido; a barra some quando não sobra nenhum pendente.
 */
let pendentes = 0;
let relogioOcupado = null;
function ocupado() {
  pendentes++;
  if (!relogioOcupado) relogioOcupado = setTimeout(() => document.body.classList.add('ocupado'), 350);
  let feito = false;
  return () => {
    if (feito) return;
    feito = true;
    if (--pendentes > 0) return;
    clearTimeout(relogioOcupado); relogioOcupado = null;
    document.body.classList.remove('ocupado');
  };
}

/**
 * Troca o texto cru do servidor por uma frase que a família entende. As mensagens que a TV já escreve em
 * português ("essa foto não existe") passam iguais, só com a 1ª letra maiúscula; as técnicas (nome de exceção,
 * código HTTP) viram uma explicação com o que fazer. O texto original fica em e.tecnico para o console.
 */
function erroAmigavel(status, texto) {
  const t = (texto || '').trim();
  if (status >= 500 && (!t || /^erro na TV:/i.test(t)))
    return 'A TV não conseguiu fazer isso agora. Tente de novo em alguns segundos; se repetir, veja a aba Registro.';
  if (status === 404 && (!t || t === 'não existe')) return 'Isso não existe mais na TV (talvez já tenha sido apagado).';
  if (/JSON inválido|use POST|método não suportado/i.test(t)) return 'O painel mandou um pedido que a TV não entendeu. Recarregue a página e tente de novo.';
  if (status === 421) return 'Abra o painel pelo endereço de sempre (o IP da TV ou tv:8080).';
  if (!t) return status === 0 ? 'Sem resposta da TV.' : `A TV recusou o pedido (código ${status}).`;
  return t.charAt(0).toUpperCase() + t.slice(1);
}

/**
 * O texto para mostrar de qualquer erro pego num catch. Erro do pedido (chamar) já vem amigável; erro de
 * programação do painel (TypeError: "Cannot read properties of undefined") vira uma frase com o que fazer,
 * e o detalhe vai para o console de quem quiser investigar.
 */
/** A TV respondeu, mas sem uma lista que a tela precisa (versão diferente, corpo vazio): a tela mostra o aviso padrão em vez de quebrar. */
function faltaLista(r, ...campos) { return !r || campos.some((c) => !Array.isArray(r[c])); }
const RESPOSTA_INCOMPLETA = () => new TypeError('resposta sem os campos esperados');

function textoErro(e) {
  if (!e) return 'Algo deu errado.';
  // fetch() que não chegou à TV também é TypeError ("Failed to fetch", "Load failed", "NetworkError").
  // Prazo esgotado de um pedido de fundo (prazo()): o navegador diz "signal timed out" em inglês.
  if (e.name === 'TimeoutError' || e.name === 'AbortError') return 'pedido demorou demais';
  if (e instanceof TypeError && /fetch|load failed|network/i.test(e.message || ''))
    return 'Não consegui falar com a TV. Confira se ela está ligada e na mesma rede.';
  if (e instanceof TypeError || e instanceof ReferenceError || e instanceof SyntaxError || e instanceof RangeError) {
    console.warn('painel:', e);
    return MSG_RESPOSTA_INESPERADA;
  }
  return e.message || String(e);
}

const MSG_RESPOSTA_INESPERADA = 'A TV respondeu de um jeito que esta tela não esperava. Recarregue a página; se continuar, '
  + 'o Sofaly da TV e o painel podem estar em versões diferentes.';

/**
 * Erro de script sem dono (caça 04/12/2026): a resposta da TV veio sem um campo que a página usa (TV de outra versão, ou
 * o painel guardado no celular mais velho que o launcher) e a carga parou no meio, sem aviso nenhum. Agora aparece a
 * mesma frase do textoErro numa faixa no alto. Só para erro de programa: falha de rede já tem a faixa "A TV não respondeu".
 */
function avisarErroSemDono(e) {
  if (!(e instanceof TypeError || e instanceof ReferenceError || e instanceof RangeError || e instanceof SyntaxError)) return;
  if (e instanceof TypeError && /fetch|load failed|network/i.test(e.message || '')) return;
  const f = $('faixaErroTela');
  if (!f) return;
  $('faixaErroTexto').textContent = textoErro(e);
  f.hidden = false;
}
window.addEventListener('unhandledrejection', (ev) => avisarErroSemDono(ev.reason));
window.addEventListener('error', (ev) => avisarErroSemDono(ev.error));
document.addEventListener('DOMContentLoaded', () => {
  const b = $('btnErroTelaFechar');
  if (b) b.addEventListener('click', () => { $('faixaErroTela').hidden = true; });
});

function mostrar(el, texto) { el.textContent = texto; el.hidden = !texto; falarResultado(el, texto); }

/**
 * Leitor de tela (08/12/2026): os 73 "status…" do painel aparecem trocando `hidden` e o texto, e isso o leitor não fala
 * (uma região viva precisa já existir na página antes do texto entrar). O resultado de uma ação ("Salvo", erro) ia só
 * para os olhos. Uma região viva única e escondida (#falaPainel) repete o texto, já na língua do painel. Só `status…`
 * (resposta a um clique): descrições que carregam com a aba não são faladas, e quem já é região viva não fala duas vezes.
 */
function falarResultado(el, texto) {
  if (!texto || !/^status/.test(el.id || '') || el.closest('[aria-live],[role="alert"],[role="status"]')) return;
  falarNaRegiao(texto);
}

/** Fala um texto (na língua do painel) pela região viva única #falaPainel; para estados que mudam sozinhos, sem elemento próprio. */
function falarNaRegiao(texto) {
  const regiao = document.getElementById('falaPainel');
  if (!regiao || !texto) return;
  const fala = (window.traduzirPainel && window.traduzirPainel(String(texto))) || String(texto);
  regiao.textContent = '';   // limpa antes: o mesmo texto de novo ("Salvo" duas vezes) também precisa ser falado
  setTimeout(() => { regiao.textContent = fala; }, 60);
}

/**
 * Quem pediu por último vence (Sala 03/12/2026, item 379): abrir Sistema duas vezes rápido rodava duas cargas ao mesmo
 * tempo, e a lista que as duas limpavam antes de esperar a TV saía dobrada. Cada carga pega um número; a que volta e
 * já não é a última não mexe em nada. Uso: const atual = novoPedido('copias'); r = await ...; if (!atual()) return;
 */
function novoPedido(chave) {
  const ultimos = novoPedido.ultimos || (novoPedido.ultimos = {});
  const meu = (ultimos[chave] || 0) + 1;
  ultimos[chave] = meu;
  return () => ultimos[chave] === meu;
}

/**
 * Câmera ou microfone com dono. O navegador demora a entregar o fluxo (pergunta da permissão, câmera abrindo): se nesse
 * meio a pessoa tocou de novo, saiu da página ou escondeu o painel, o fluxo que chega tarde não é de ninguém e ficaria
 * ligado escondido. Aqui ele é desligado na hora e volta null. Quem fecha chama largarMidia com a mesma chave.
 */
async function abrirMidia(chave, pedido) {
  const atual = novoPedido('midia:' + chave);
  const fluxo = await navigator.mediaDevices.getUserMedia(pedido);
  if (atual()) return fluxo;
  fluxo.getTracks().forEach((t) => t.stop());
  return null;
}
function largarMidia(chave) { novoPedido('midia:' + chave); }

/**
 * PNG em base64 (o QR que a TV desenha) num <img>. A CSP do painel (PainelHttp: img-src 'self' blob:) bloqueia
 * imagem em data: (base64 no endereço), e o QR do convite e o da chave de recuperação apareciam quebrados (Sala 03/12, itens 343 e 377):
 * vira um blob: e o anterior do mesmo <img> é solto.
 */
function imagemDeBase64(img, base64, tipo = 'image/png') {
  soltarImagem(img);
  const bin = atob(base64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  const url = URL.createObjectURL(new Blob([bytes], { type: tipo }));
  img.dataset.blob = url;
  img.src = url;
  return url;
}
/** Tira a imagem do <img> e solta o blob: dela (some da memória da página). */
function soltarImagem(img) {
  if (img.dataset.blob) { URL.revokeObjectURL(img.dataset.blob); delete img.dataset.blob; }
  img.removeAttribute('src');
}

// ---------- entrar ----------

function mostrarEntrar(aviso) {
  fecharModalAberto();
  mostrar($('avisoEntrar'), aviso || '');
  $('telaPainel').hidden = true;
  $('telaEntrar').hidden = false;
  escondidosAbertos = false;   // quem entrar depois vê os apps ocultos fechados de novo
  if (typeof desligarEventos === 'function') desligarEventos();   // ui.js (carrega depois deste): a TV só tem 2 vagas ao vivo
  const faixaTexto = $('faixaPedeTexto'); if (faixaTexto) faixaTexto.hidden = true;   // na tela de entrar não vale
  $('campoPin').value = '';
  $('campoPin').focus();
}

$('formEntrar').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const btn = $('btnEntrar');
  btn.disabled = true;
  mostrar($('erroEntrar'), '');
  const pin = $('campoPin').value;
  if (!pinValido(pin)) { mostrar($('erroEntrar'), 'O PIN tem de 6 a 12 números.'); btn.disabled = false; return; }
  try {
    await chamar('POST', '/api/entrar', { pin });
    mostrar($('avisoEntrar'), '');
    await abrirPainel();
  } catch (e) {
    let msg = textoErro(e);
    if (e.dados && e.dados.restantes) msg += ` (mais ${e.dados.restantes} tentativa(s) antes de bloquear)`;
    mostrar($('erroEntrar'), msg);
    $('campoPin').value = '';
  } finally {
    btn.disabled = false;
  }
});

$('btnSair').addEventListener('click', async () => {
  try { await chamar('POST', '/api/sair'); } catch (e) { /* tanto faz */ }
  mostrarEntrar();
});

// Os scripts que carregam depois deste (sofy-page.js, navigation.js, companion.js...) escutam o evento "aba". Quando o
// /api/estado respondia antes deles rodarem, o 1º "aba" passava batido: aba Sofy presa em "Lendo…" (Sala 22/12) e a
// porta Na TV sem contagem (#2322). DOMContentLoaded só dispara depois de todos os scripts com defer.
const scriptsProntos = new Promise((ok) => document.addEventListener('DOMContentLoaded', ok, { once: true }));

async function abrirPainel() {
  await scriptsProntos;
  $('telaEntrar').hidden = true;
  $('telaPainel').hidden = false;
  try { await atualizarEstado(); } catch (e) {
    // A TV não respondeu: painel sem abas nem dados não serve, e o motivo saía na tela de entrar, que estava escondida.
    $('telaPainel').hidden = true;
    $('telaEntrar').hidden = false;
    throw e;
  }
  mudarAba(location.hash.slice(1) || 'inicio', false);
  // Ideia 55: o compartilhar pode ter chegado antes do login. Aqui vale para toda entrada (PIN, digital, QR, convite):
  // quem entrava pela digital ficava sem o quadro "Mandar para a TV?".
  if (!$('telaPainel').hidden) enviarCompartilhado();
}

let ultimoEstado = {};
async function atualizarEstado() {
  const e = await chamar('GET', '/api/estado');
  if (!e.logado) { mostrarEntrar(); return; }
  ultimoEstado = e;
  aplicarContraste(e.altoContraste);
  aplicarVisual(e.visual, e.coresIcones);
  aplicarPapel(e);
  $('nomeAparelho').textContent = e.aparelho;
  document.title = e.aparelho;
  aplicarNaTela(e.naTela);
  aplicarPedeTexto(e.pedeTexto);
  atualizarContexto().catch(() => {});
  atualizarOutrasTvs().catch(() => {});
}

/**
 * Item 7 (Brainstorm 26/11/2026): a TV abriu o teclado (busca, senha de Wi-Fi). No Controle, abre o Teclado e põe o
 * cursor no campo; nas outras abas, mostra a faixa "A TV está pedindo texto · Digitar aqui". Vem do /api/estado e dos
 * eventos ao vivo (ui.js), que levam o mesmo campo.
 */
let pediaTexto = false;
function abrirTecladoDoControle() {
  const aba = document.querySelector('.abas-controle [data-painel="pcTeclado"]');
  if (aba && aba.getAttribute('aria-selected') !== 'true') aba.click();
  const campo = $('campoTexto');
  if (campo) campo.focus();
}
function aplicarPedeTexto(pede) {
  const faixa = $('faixaPedeTexto');
  if (!faixa) return;
  pede = pede === true;
  const noControle = !$('abaControle').hidden;
  if (pede && !pediaTexto && noControle) abrirTecladoDoControle();
  faixa.hidden = !pede || noControle;
  pediaTexto = pede;
}
document.addEventListener('DOMContentLoaded', () => {
  const b = $('btnPedeTexto');
  if (b) b.addEventListener('click', () => { $('faixaPedeTexto').hidden = true; mudarAba('controle'); setTimeout(abrirTecladoDoControle, 50); });
});

/** Mostra "o que está na TV" no topo e no Início (vem do /api/estado e dos eventos ao vivo, ui.js). */
function aplicarNaTela(naTela) {
  if (!naTela) return;
  ultimoEstado.naTela = naTela;
  $('naTela').textContent = 'TV: ' + naTela;
  $('inicioNaTela').textContent = naTela;
  $('inicioNaTela').classList.toggle('dormindo', naTela === 'em espera');
}

/**
 * A fila da ilha da TV (compromisso, despertador, música, recado...) sob "o que está na TV". Os textos já vêm traduzidos
 * pela TV; aqui só viram itens de lista com textContent (nunca HTML). Lista vazia: some.
 */
async function atualizarContexto() {
  const alvo = $('inicioContexto');
  if (!alvo) return;
  const r = await chamar('GET', '/api/extras/ideias/contexto');
  alvo.textContent = '';
  const itens = (r && r.itens) || [];
  itens.forEach((it) => {
    const li = document.createElement('li');
    li.textContent = it.texto;
    li.classList.toggle('atencao', it.atencao === true);
    li.classList.toggle('tocando', it.tocando === true);
    alvo.append(li);
  });
  alvo.hidden = itens.length === 0;
}

// Outras TVs da casa com o painel ligado (achadas por mDNS na rede). Cada uma tem o próprio PIN: o link só leva até lá.
async function atualizarOutrasTvs() {
  const r = await chamar('GET', '/api/tvs');
  const alvo = $('outrasTvs');
  alvo.textContent = '';
  if (!r.outras || !r.outras.length) { alvo.hidden = true; return; }
  alvo.append('Outras TVs: ');
  r.outras.forEach((t, i) => {
    if (i) alvo.append(' · ');
    const a = document.createElement('a');
    a.href = t.url;
    a.textContent = `${t.nome} (${t.id})`;   // textContent: o nome vem da rede, nunca vira HTML
    alvo.append(a);
  });
  alvo.hidden = false;
}

// Atualiza "o que está na TV" a cada 30 s, só com a aba do navegador visível (custo zero com a aba escondida).
// Só atualizarEstado(): ele já chama atualizarContexto(). Chamar os dois aqui lia a ilha (com as MediaSessions) 2x.
setInterval(() => {
  if (document.visibilityState === 'visible' && !$('telaPainel').hidden) atualizarEstado().catch(() => {});
}, 30000);

// ---------- abas ----------

/**
 * O que carregar ao abrir cada aba. Aba nova: basta a <section id="abaNome"> + um botão data-aba="nome"; se precisar
 * carregar algo, ou põe aqui, ou escuta o evento "aba" (document.addEventListener('aba', e => e.detail === 'nome' ...)),
 * como o extras.js faz. Assim um PR novo não precisa mexer nesta função (menos conflito entre PRs).
 * Painel v3 (16/11/2026): as chaves daqui são os nomes ANTIGOS das abas ("config", "extras"...). Cada página nova diz
 * em PAGINAS quais deles ela acorda, porque os cartões de uma aba antiga foram para páginas diferentes.
 */
const AO_ABRIR = {
  apps: () => carregarApps(),
  tv: () => carregarTv(),
  controle: () => atualizarFoto(),
  clima: () => carregarClima(),
  desligar: () => carregarAutoDesligar(),
  saude: () => carregarSaude(),
  fotos: () => { carregarFotos(); carregarVideos(); carregarPerfis(); },
  rede: () => carregarRede(),
  claude: () => carregarMcp(),
  roteador: () => { carregarRoteador(); carregarDns(); carregarAdGuard(); },
  registro: () => { carregarRegistro(); if (typeof carregarChaves === 'function') carregarChaves(); },   // + digital (chave.js)
  backup: () => { carregarCopias(); carregarNoturno(); acompanharDrive(); },
  config: () => carregarConfig(),
  arquivos: () => abrirPasta(pastaAtual),
};

/**
 * Painel v3 (16/11/2026): 5 seções na navegação (Início, Controle, Na TV, Casa e família, Ajustes) e páginas dentro
 * delas. [grupo] = a seção que fica acesa na navegação; [acorda] = os nomes antigos de aba cujo carregamento roda (AO_ABRIR
 * acima e o evento "aba" que extras.js, ideias.js, addons.js... escutam). Uma página com cartões que vieram do antigo
 * Extras acorda "extras", e assim os scripts deles continuam iguais.
 */
const PAGINAS = {
  inicio: { acorda: ['inicio'] },
  controle: { acorda: ['controle'] },
  sofy: { acorda: [] },   // recados da Sofy (sofy-page.js, estudo do painel PR 5)
  natv: { acorda: [] },
  tudo: { acorda: [] },   // celular: Na TV + Configurações numa tela (navigation.js)
  apps: { grupo: 'natv', acorda: ['apps'] },
  loja: { grupo: 'natv', acorda: ['extras'] },
  arquivos: { grupo: 'natv', acorda: ['arquivos'] },
  // Configurações: as mesmas abas da TV, na mesma ordem (ConfigLauncherActivity.abas). Pedido do Paulo (16/11/2026):
  // "o painel web tem que ser muito parecido com o painel de configurações do launcher na TV".
  ajustes: { acorda: [] },
  telainicial: { grupo: 'ajustes', acorda: ['config', 'clima', 'extras'] },
  tvfilmes: { grupo: 'ajustes', acorda: ['tv', 'config', 'extras', 'fotos'] },
  familia: { grupo: 'ajustes', acorda: ['config', 'extras'] },
  energia: { grupo: 'ajustes', acorda: ['config', 'desligar', 'fotos', 'extras'] },
  celular: { grupo: 'ajustes', acorda: ['celular'] },   // celular como parceiro (companion.js, 24/11/2026)
  casa: { grupo: 'ajustes', acorda: ['extras'] },
  remoto: { grupo: 'ajustes', acorda: ['config', 'extras', 'claude', 'ia', 'registro'] },
  sistema: { grupo: 'ajustes', acorda: ['saude', 'extras', 'backup'] },
  avancado: { grupo: 'ajustes', acorda: ['rede', 'roteador', 'config', 'extras'] },
};
/** Nomes antigos (links salvos, avisos do celular, QR das Configurações da TV de versões anteriores). */
const APELIDOS = {
  extras: 'ajustes', config: 'ajustes', mais: 'ajustes', claude: 'remoto', ia: 'remoto', registro: 'remoto', roteador: 'avancado',
  rede: 'avancado', saude: 'sistema', backup: 'sistema', tv: 'tvfilmes', fotos: 'energia',
};

/** "arquivos" -> "abaArquivos" (o id da <section>). */
const idDaAba = (nome) => 'aba' + nome.charAt(0).toUpperCase() + nome.slice(1);

let paginaAtual = 'inicio';
/** A página aberta tem os cartões da aba antiga [antiga]? (Para os relógios que só atualizam com a aba à vista.) */
const abaAberta = (antiga) => !$('telaPainel').hidden && ((PAGINAS[paginaAtual] || {}).acorda || []).includes(antiga);

/**
 * Mostra uma página e esconde as outras. [historico]=false quando veio do botão Voltar do navegador (não empilha de
 * novo). O endereço ganha "#nome": recarregar a página ou mandar o link abre na mesma página.
 */
// Elevação 18.1: família e visita veem só as páginas do papel (a TV também barra cada pedido, PapeisPainel.kt).
let paginasDoPapel = [];
function aplicarPapel(e) {
  paginasDoPapel = Array.isArray(e.paginas) ? e.paginas : [];
  document.body.dataset.papel = e.papel || 'dono';
  for (const b of document.querySelectorAll('.aba[data-aba]'))
    b.hidden = paginasDoPapel.length > 0 && !paginasDoPapel.includes(b.dataset.aba);
}

/** Links que abrem uma página já num cartão (QR "Adicionar add-on" da TV, 18/11/2026): nome -> [página, id do cartão]. */
const ANCORAS = { addons: ['tvfilmes', 'cartaoAddons'] };

function mudarAba(nome, historico = true) {
  const ancora = ANCORAS[nome];
  if (ancora) nome = ancora[0];
  nome = APELIDOS[nome] || nome;
  if (paginasDoPapel.length && !paginasDoPapel.includes(nome) && nome !== 'tudo') nome = paginasDoPapel[0];
  if (!nome || !PAGINAS[nome] || !$(idDaAba(nome))) nome = 'inicio';
  paginaAtual = nome;
  const secao = PAGINAS[nome].grupo || nome;
  for (const b of document.querySelectorAll('.aba')) {
    // Seção (Início, Controle, Na TV, Configurações) acende pelo grupo; página da coluna do computador, só ela.
    const ativa = b.dataset.aba === (b.classList.contains('sub') ? nome : secao);
    b.classList.toggle('ativa', ativa);
    // Rodada v14 (viés #14, Hick): as páginas de Na TV e Configurações só aparecem na coluna quando a pessoa está naquela seção.
    if (b.classList.contains('sub')) b.classList.toggle('recolhida', (PAGINAS[b.dataset.aba] || {}).grupo !== secao);
    if (ativa) b.setAttribute('aria-current', 'page'); else b.removeAttribute('aria-current');
  }
  for (const s of document.querySelectorAll('.painel-aba')) s.hidden = s.id !== idDaAba(nome);
  if (nome !== 'controle') pararFoto();
  const acorda = PAGINAS[nome].acorda;
  // Primeiro um evento com o nome da própria página (quem escuta "sair de X" para o que estava fazendo), depois os antigos.
  if (!acorda.includes(nome)) document.dispatchEvent(new CustomEvent('aba', { detail: nome }));
  for (const antiga of acorda) {
    const carregar = AO_ABRIR[antiga];
    if (carregar) Promise.resolve().then(carregar).catch((e) => console.warn(antiga, e));
    document.dispatchEvent(new CustomEvent('aba', { detail: antiga }));
  }
  if (historico && location.hash !== '#' + nome) history.pushState(null, '', '#' + nome);
  const cartao = ancora && nome === ancora[0] ? $(ancora[1]) : null;
  if (cartao) requestAnimationFrame(() => cartao.scrollIntoView({ block: 'start' })); else window.scrollTo(0, 0);
  // A faixa "A TV está pedindo texto" some ao entrar no Controle e volta ao sair (revisor 26/11).
  aplicarPedeTexto(pediaTexto);
}
// Um ouvinte só, no documento: vale também para os botões criados depois (a tela "Mais", os atalhos do Início).
document.addEventListener('click', (ev) => {
  const b = ev.target.closest('[data-aba]');
  if (b && !$('telaPainel').hidden) {
    ev.preventDefault();
    // Porta com prateleira (Jogar → Jogos, vieses rodada 4): a lista de Apps abre já na prateleira, sem busca por cima.
    if (b.dataset.prateleira) { prateleiraPendente = b.dataset.prateleira; $('busca').value = ''; }
    mudarAba(b.dataset.aba);
    if (b.dataset.prateleira) irAPrateleira();
  }
});
// Toque num aviso do celular com o painel já aberto (sw.js, ideia 38): vai para a aba que resolve o aviso.
if ('serviceWorker' in navigator) navigator.serviceWorker.addEventListener('message', (ev) => {
  if (ev.data && typeof ev.data.aba === 'string' && !$('telaPainel').hidden) mudarAba(ev.data.aba);
});
window.addEventListener('popstate', () => { if (!$('telaPainel').hidden && !location.hash.startsWith('#qr=')) mudarAba(location.hash.slice(1), false); });

// ---------- confirmação (e PIN de novo) ----------

function pinValido(pin) { return /^[0-9]{6,12}$/.test(pin); }

let fecharModalAberto = () => {};
let modalAtual = 0;   // cada confirmar() ganha um número: resposta atrasada de um quadro antigo não mexe no novo

/**
 * Pergunta antes de uma ação sem volta. Se o launcher responder que precisa do PIN (passaram 5 min desde a
 * última vez), o mesmo quadro mostra o campo de PIN, confirma no launcher e tenta a ação de novo.
 */
/** [perigo]=false para ação que se desfaz (ocultar, parar): o botão de confirmar fica azul em vez de vermelho. */
function confirmar(titulo, texto, rotuloOk, fazer, perigo = true) {
  fecharModalAberto();
  const meu = ++modalAtual;
  const origem = document.activeElement;   // para devolver o foco a quem abriu (WCAG 2.4.3)
  return new Promise((resolve) => {
    $('tituloModal').textContent = titulo;
    $('textoModal').textContent = texto;
    $('btnOkModal').textContent = rotuloOk;
    $('btnOkModal').className = perigo ? 'botao-perigo' : 'botao-primario';
    $('pinModal').hidden = true;
    $('pinModal').value = '';
    mostrar($('erroModal'), '');
    mostrar($('progressoModal'), '');
    $('btnOkModal').disabled = false;
    $('btnCancelarModal').disabled = false;
    $('modal').hidden = false;
    $('btnOkModal').focus();

    const fechar = (resultado) => {
      if (meu !== modalAtual) return;
      modalAtual++;
      fecharModalAberto = () => {};
      $('modal').hidden = true;
      $('formModal').onsubmit = null;
      $('btnCancelarModal').onclick = null;
      $('modal').onkeydown = null;
      if (origem && origem.isConnected && typeof origem.focus === 'function') origem.focus();
      resolve(resultado);
    };
    fecharModalAberto = () => fechar(null);
    $('btnCancelarModal').onclick = () => fechar(null);
    // Teclado: Esc cancela (menos com o pedido em andamento) e o Tab fica preso no quadro (aria-modal não prende sozinho).
    $('modal').onkeydown = (ev) => {
      if (ev.key === 'Escape') {
        if (!$('btnCancelarModal').disabled) { ev.preventDefault(); fechar(null); }
        return;
      }
      if (ev.key !== 'Tab') return;
      const itens = [...$('formModal').querySelectorAll('input, button')]
        .filter((e) => !e.disabled && !e.hidden && e.offsetParent !== null);
      if (!itens.length) { ev.preventDefault(); return; }
      const primeiro = itens[0], ultimo = itens[itens.length - 1];
      if (!$('modal').contains(document.activeElement)) { ev.preventDefault(); primeiro.focus(); }
      else if (ev.shiftKey && document.activeElement === primeiro) { ev.preventDefault(); ultimo.focus(); }
      else if (!ev.shiftKey && document.activeElement === ultimo) { ev.preventDefault(); primeiro.focus(); }
    };
    $('formModal').onsubmit = async (ev) => {
      ev.preventDefault();
      if (meu !== modalAtual) return;
      const pedirPin = !$('pinModal').hidden;
      if (pedirPin && !pinValido($('pinModal').value)) {
        mostrar($('erroModal'), 'Digite o PIN (6 a 12 números).');
        return;
      }
      // Enquanto o pedido roda, nem confirmar de novo nem cancelar: a ação já foi para a TV e não para no meio.
      $('btnOkModal').disabled = true;
      $('btnCancelarModal').disabled = true;
      mostrar($('erroModal'), '');
      try {
        if (pedirPin) {
          await chamar('POST', '/api/confirmar', { pin: $('pinModal').value });
          $('pinModal').hidden = true;   // confirmado: uma nova tentativa da ação não reenvia o PIN
        }
        const r = await fazer();
        // Ação feita que não devolve nada não pode sair igual a "cancelou" (null): quem chama testa o resultado.
        fechar(r === undefined ? true : r);
      } catch (e) {
        if (meu !== modalAtual) return;
        if (e instanceof PrecisaPin) {
          $('pinModal').hidden = false;
          $('pinModal').value = '';
          $('pinModal').focus();
          mostrar($('erroModal'), 'Por segurança, digite o PIN de novo.');
        } else {
          let msg = textoErro(e);
          if (e.dados && e.dados.restantes) msg += ` (mais ${e.dados.restantes} tentativa(s) antes de bloquear)`;
          mostrar($('erroModal'), msg);
          $('pinModal').value = '';
        }
      } finally {
        if (meu === modalAtual) {
          $('btnOkModal').disabled = false;
          $('btnCancelarModal').disabled = false;
        }
      }
    };
  });
}

/** A TV está em uso agora? Devolve o nome do que está na tela, ou '' se está em espera ou na tela inicial. */
async function tvEmUso() {
  await atualizarEstado().catch(() => {});
  const naTela = ultimoEstado.naTela || '';
  return (naTela && naTela !== 'em espera' && naTela !== 'na tela inicial' && naTela !== 'ligada') ? naTela : '';
}

// ---------- aplicativos ----------

/** As prateleiras (ids de AppShelf.Shelf, na ordem da TV) e o nome de cada uma. */
const PRATELEIRAS = new Map([
  ['entertainment', 'Filmes e séries'], ['video', 'Vídeos'], ['sports', 'Esportes'], ['kids', 'Infantil'],
  ['music_audio', 'Música e áudio'], ['news', 'Notícias'], ['games', 'Jogos'], ['education', 'Educação'],
  ['health_fitness', 'Saúde e exercício'], ['lifestyle', 'Estilo de vida'], ['tools', 'Ferramentas'],
  ['system', 'Sistema'], ['other', 'Outros'],
]);

/** Estado vazio/erro da aba Apps: o aviso vira cartão centralizado e aparece o botão "Tentar de novo" (alvo grande, Fitts). */
function estadoApps(ligado) {
  $('statusApps').classList.toggle('estado-vazio', ligado);
  $('btnAppsTentar').hidden = !ligado;
}
$('btnAppsTentar').addEventListener('click', () => carregarApps());

let usoHoje = {};
async function carregarApps() {
  estadoApps(false);
  mostrar($('statusApps'), 'Carregando…');
  try {
    // O uso costuma chegar antes da lista: desenhar sem ela dizia "Nenhum app." até a lista chegar.
    chamar('GET', '/api/uso').then((u) => { usoHoje = u.minutos || {}; if (apps.length) desenharApps(); }).catch(() => {});
    const r = await chamar('GET', '/api/apps');
    apps = r.apps.sort((a, b) => a.nome.localeCompare(b.nome, localPainel()));
    desenharApps();
    irAPrateleira();   // veio pela porta Jogar do Início: rola até a prateleira Jogos
  } catch (e) {
    mostrar($('statusApps'), 'Não consegui listar: ' + textoErro(e));
    estadoApps(true);   // erro: cartão centralizado com o botão de tentar de novo (em vez de só uma linha cinza)
  }
}


/**
 * Na TV (v11): o estado de agora em cada porta, com as MESMAS frases que a página de dentro já mostra (e que já estão
 * nas 26 línguas): a contagem de apps (contagemApps) e o espaço livre (espacoArquivos). Falhou = a linha fica vazia e some.
 */
/** Prévia visual nas portas da Na TV (v12, só tela alta; zero texto novo): até 8 ícones dos apps que a pessoa instalou e a barra de espaço livre (a mesma conta do texto ao lado). */
function desenharPreviaApps(lista) {
  const alvo = $('previaNatvApps');
  if (!alvo) return;
  // Os escondidos só aparecem depois do PIN (prateleira Escondidos): não entram na prévia. Vão até 16 candidatos; o CSS
  // mostra no máximo 8, numa linha só de ícones inteiros (Sala, v511662, 22/12/2026: fileira com espaço vazio e o último ícone cortado).
  alvo.replaceChildren(...lista.filter((a) => !a.sistema && !a.oculto).slice(0, 16).map((a) => {
    const img = document.createElement('img');
    img.alt = ''; img.src = '/api/apps/' + encodeURIComponent(a.pacote) + '/icone';
    // Ícone que não chegou vira o desenho padrão de app, no mesmo lugar: a falha continua à vista, sem buraco.
    img.onerror = () => {
      const padrao = document.createElement('span');
      padrao.innerHTML = '<svg class="i" aria-hidden="true"><use href="#i-apps"/></svg>';
      img.replaceWith(padrao);
    };
    return img;
  }));
}
function desenharPreviaEspaco(livre, total) {
  const usado = $('previaNatvArquivosUsado');
  if (!usado || !total) return;
  usado.style.width = Math.max(2, Math.min(100, Math.round(100 * livre / total))) + '%';
}
let estadoNatvEm = 0;
function carregarEstadoNaTv() {
  if (Date.now() - estadoNatvEm < 30000) return;
  estadoNatvEm = Date.now();
  desenharUso('natvUso');
  chamar('GET', '/api/apps').then((r) => {
    const sistema = r.apps.filter((a) => a.sistema).length;
    // Mesmo critério da lista de Apps com "mostrar sistema" desligado (visivelNaLista): o primeiro número é o que a lista mostra.
    const mostrados = r.apps.filter((a) => !a.sistema || a.abrivel || a.oculto).length;
    desenharPreviaApps(r.apps);
    estadoDaPorta('estadoNatvApps', [`${mostrados} de ${r.apps.length} apps na TV (${r.apps.length - sistema} instalados por você, ${sistema} do sistema)`], 'ok');
  }).catch(() => {});
  chamar('GET', '/api/arquivos?caminho=').then((r) => {
    // Sem os dois números a linha ficaria "— de —": melhor nenhuma linha do que uma sem dado.
    if (!Number.isFinite(r.livre) || !Number.isFinite(r.total) || !(r.total > 0)) return;
    desenharPreviaEspaco(r.livre, r.total);
    estadoDaPorta('estadoNatvArquivos', [`Livre na TV: ${tamanhoLegivel(r.livre)} de ${tamanhoLegivel(r.total)}`], 'ok');
  }).catch(() => {});
  // Prévia da loja curada (v10): os nomes dos primeiros apps (dados, sem texto novo) mostram o que a porta guarda.
  chamar('GET', '/api/extras/loja').then((r) => {
    const alvo = $('previaNatvLoja');
    if (!alvo || !Array.isArray(r.apps)) return;
    alvo.replaceChildren(...r.apps.slice(0, 4).map((a) => {
      const c = document.createElement('span'); c.textContent = a.nome; return c;
    }));
  }).catch(() => {});
}
document.addEventListener('aba', () => { if (paginaAtual === 'natv') carregarEstadoNaTv(); });

$('busca').addEventListener('input', desenharApps);
// "apps do sistema" vem DESMARCADO (vieses rodada 4, 15/12/2026: padrão marcado enchia a lista de pacotes do sistema que
// ninguém abre; os do sistema que abrem e os ocultos continuam na lista) e o navegador lembra a escolha da pessoa.
$('mostrarSistema').checked = false;
try { if (localStorage.getItem('mostrarSistema') === '1') $('mostrarSistema').checked = true; } catch (e) { /* sem armazenamento */ }
$('mostrarSistema').addEventListener('change', () => {
  try { localStorage.setItem('mostrarSistema', $('mostrarSistema').checked ? '1' : '0'); } catch (e) { /* tanto faz */ }
  desenharApps();
});

/** Sem "apps do sistema": só os instalados por você, os que têm tela de abrir e os ocultos (para poder reexibir). */
function visivelNaLista(a) {
  if ($('mostrarSistema').checked) return true;
  return !a.sistema || a.abrivel || a.oculto;
}

function selo(texto, classe) {
  const s = document.createElement('span');
  s.className = 'selo' + (classe ? ' ' + classe : '');
  s.textContent = texto;
  return s;
}

function desenharApps() {
  const termo = $('busca').value.trim().toLowerCase();
  const lista = $('listaApps');
  lista.replaceChildren();
  const filtrados = apps.filter((a) => visivelNaLista(a) &&
    (!termo || a.nome.toLowerCase().includes(termo) || a.pacote.toLowerCase().includes(termo)));
  mostrar($('statusApps'), filtrados.length ? '' : 'Nenhum app.');
  estadoApps(!filtrados.length && !apps.length);   // lista vazia de verdade (a TV não devolveu app): mesmo cartão com o botão
  const sistema = apps.filter((a) => a.sistema).length;
  $('contagemApps').textContent = `${filtrados.length} de ${apps.length} apps na TV (${apps.length - sistema} instalados por você, ${sistema} do sistema)`;
  // Estudo do painel (PR 5): como na TV, os escondidos ficam numa prateleira à parte que só abre com o PIN, e os
  // congelados (desativados, fora os escondidos) numa prateleira com Descongelar. Nos outros lugares eles não aparecem.
  const escondidos = filtrados.filter((a) => a.oculto);
  const congelados = filtrados.filter((a) => !a.oculto && a.desativado);
  const resto = filtrados.filter((a) => !a.oculto && !a.desativado);
  // Com busca: lista corrida (os escondidos só com a prateleira aberta pelo PIN).
  if (termo) {
    for (const a of [...resto, ...congelados, ...(escondidosAbertos ? escondidos : [])]) lista.appendChild(linhaApp(a));
  } else {
    // Sem busca: em prateleiras, na mesma ordem e com os mesmos nomes da tela Todos os apps da TV (AppShelf, 20/11/2026).
    for (const [id, nome] of PRATELEIRAS) {
      const doGrupo = resto.filter((a) => (PRATELEIRAS.has(a.categoria) ? a.categoria : 'other') === id);
      if (!doGrupo.length) continue;
      lista.appendChild(tituloPrateleira(nome, id));
      for (const a of doGrupo) lista.appendChild(linhaApp(a));
    }
    if (congelados.length) {
      lista.appendChild(tituloPrateleira('Congelados'));
      for (const a of congelados) lista.appendChild(linhaApp(a));
    }
  }
  if (escondidos.length) {
    lista.appendChild(tituloPrateleira('Escondidos'));
    if (escondidosAbertos) { for (const a of escondidos) lista.appendChild(linhaApp(a)); return; }
    const b = document.createElement('button');
    b.type = 'button';
    b.className = 'botao-secundario abrir-escondidos';
    b.textContent = 'Mostrar os escondidos (pede o PIN)';
    b.addEventListener('click', async () => {
      const ok = await confirmar('Mostrar os escondidos', 'Os apps escondidos aparecem aqui até você fechar o painel.', 'Mostrar',
        () => chamar('GET', '/api/elevada'), false);
      if (ok) { escondidosAbertos = true; desenharApps(); }
    });
    lista.appendChild(b);
  }
}

let escondidosAbertos = false;
function tituloPrateleira(nome, id) {
  const t = document.createElement('h3');
  t.className = 'titulo-prateleira';
  t.textContent = nome;
  if (id) t.id = 'prateleira-' + id;
  return t;
}

/** Prateleira que uma porta pediu (ex.: Jogar → 'games'); a lista pode chegar depois do clique, então carregarApps tenta de novo. */
let prateleiraPendente = '';
function irAPrateleira() {
  if (!prateleiraPendente) return;
  const alvo = $('prateleira-' + prateleiraPendente);
  if (!alvo) {
    // Lista já carregada e sem essa prateleira: diz o porquê em vez de parar no topo calado.
    if (apps.length) { mostrar($('statusApps'), 'Nenhum jogo instalado na TV.'); prateleiraPendente = ''; }
    return;
  }
  prateleiraPendente = '';
  setTimeout(() => manterNaVista(alvo), 150);
}


function linhaApp(a) {
  const linha = document.createElement('div');
  linha.className = 'linha-app';
  if (modoLote) {
    // Seleção de vários: app protegido (o próprio launcher, o launcherx…) não entra em nenhuma ação em lote.
    const c = document.createElement('input');
    c.type = 'checkbox'; c.className = 'marca-lote';
    c.setAttribute('aria-label', 'Selecionar ' + a.nome);
    // Essencial (Play Services, teclado, a HOME…) também fica fora: em lote é fácil marcar sem ler a ficha.
    c.disabled = !!a.protegido || a.risco === 'essencial';
    if (c.disabled) c.title = 'Este app não entra em ações em lote (abra Detalhes)';
    c.checked = selecionados.has(a.pacote);
    c.addEventListener('change', () => { if (c.checked) selecionados.add(a.pacote); else selecionados.delete(a.pacote); atualizarLote(); });
    linha.appendChild(c);
    linha.classList.toggle('marcada', c.checked);
  }

  const img = document.createElement('img');
  img.loading = 'lazy';
  img.alt = '';
  // A TV entrega um ícone por vez (~60 ms cada): até chegar, o quadrado pulsa em vez de parecer vazio (painel real 10/12/2026).
  img.classList.add('carregando');
  img.onload = () => img.classList.remove('carregando');
  img.onerror = () => { img.classList.remove('carregando'); img.style.visibility = 'hidden'; };   // sem ícone: quadrado vazio, sem o símbolo de imagem quebrada
  img.src = '/api/apps/' + encodeURIComponent(a.pacote) + '/icone';
  linha.appendChild(img);

  const info = document.createElement('div');
  info.className = 'info';
  const nome = document.createElement('span');
  nome.className = 'nome';
  nome.textContent = a.nome;
  const pacote = document.createElement('span');
  pacote.className = 'pacote';
  pacote.textContent = a.pacote + (a.versao ? ' · ' + a.versao : '') + (usoHoje[a.pacote] ? ` · hoje: ${usoHoje[a.pacote]} min` : '');
  const selos = document.createElement('div');
  selos.className = 'selos';
  if (a.oculto) selos.appendChild(selo('escondido', 'oculto'));
  if (a.desativado) selos.appendChild(selo('desativado'));
  if (a.sistema) selos.appendChild(selo('sistema'));
  if (a.ocultoPeloLauncher) selos.appendChild(selo('o Sofaly esconde sozinho'));
  if (a.risco) selos.appendChild(selo(a.risco, 'risco-' + a.risco.replace(/\s+/g, '-')));
  info.append(nome, pacote, selos);
  linha.appendChild(info);

  const acoes = document.createElement('div');
  acoes.className = 'acoes';
  const bp = document.createElement('button');
  bp.className = 'botao-secundario';
  bp.textContent = 'Detalhes';
  bp.addEventListener('click', () => abrirPermissoes(a));
  acoes.appendChild(bp);
  if (a.protegido) {
    const p = document.createElement('span');
    p.className = 'protegido';
    p.textContent = 'protegido';
    acoes.appendChild(p);
  } else {
    if (a.podeOcultar) {
      const b = document.createElement('button');
      b.className = 'botao-secundario';
      b.textContent = a.oculto ? 'Mostrar' : 'Esconder';
      b.addEventListener('click', () => alternarOculto(a, b));
      acoes.appendChild(b);
    }
    if (a.desativado && !a.oculto) {
      // Congelado (pm disable-user): descongelar devolve o app com os dados, como estava (Congelar.kt).
      const b = document.createElement('button');
      b.className = 'botao-secundario';
      b.textContent = 'Descongelar';
      b.addEventListener('click', async () => {
        b.disabled = true;
        const fazer = () => chamar('POST', '/api/apps/' + encodeURIComponent(a.pacote) + '/descongelar', {});
        try {
          try { await fazer(); }
          catch (e) {
            if (!(e instanceof PrecisaPin)) throw e;
            // Descongelar pede o PIN (o servidor exige): o modal pede e tenta outra vez.
            const ok = await confirmar('Confirme o PIN', 'Esta opção pede o PIN do painel.', 'Confirmar', fazer, false);
            if (!ok) { b.disabled = false; return; }
          }
          a.desativado = false;
          aviso('Descongelado.', 'ok');
          desenharApps();
        } catch (e) { aviso(textoErro(e), 'erro'); b.disabled = false; }
      });
      acoes.appendChild(b);
    }
    if (a.podeDesinstalar) {
      const b = document.createElement('button');
      b.className = 'botao-perigo';
      b.textContent = 'Desinstalar';
      b.addEventListener('click', () => desinstalar(a));
      acoes.appendChild(b);
    }
  }
  linha.appendChild(acoes);
  return linha;
}

async function alternarOculto(a, botao) {
  const fazer = () => chamar('POST', '/api/apps/' + encodeURIComponent(a.pacote) + '/ocultar', { oculto: !a.oculto });
  botao.disabled = true;
  try {
    // App que não é "seguro": mostra antes o que para de funcionar (vem da ficha).
    if (!a.oculto && a.risco && a.risco !== 'seguro') {
      const f = await chamar('GET', '/api/apps/' + encodeURIComponent(a.pacote) + '/ficha').catch(() => null);
      const emUso = await tvEmUso();
      const ok = await confirmar('Esconder ' + a.nome + '?',
        `Risco ao esconder: ${a.risco}. ${f ? f.efeito : ''}` + (emUso ? ` A TV está em uso agora (${emUso}).` : ''), 'Esconder mesmo assim', fazer, a.risco === 'essencial');
      if (!ok) { botao.disabled = false; return; }
      a.oculto = true;
      desenharApps();
      return;
    }
    // Ocultar fecha o app na hora. Com a TV em uso, pergunta antes (a família pode estar vendo justamente ele).
    const emUso = a.oculto ? '' : await tvEmUso();
    if (emUso) {
      const ok = await confirmar('Esconder ' + a.nome + '?',
        `A TV está em uso agora (${emUso}). Esconder fecha o app na hora, se for ele que está na tela.`, 'Esconder', fazer, false);
      if (!ok) { botao.disabled = false; return; }
    } else {
      try { await fazer(); }
      catch (e) {
        if (!(e instanceof PrecisaPin)) throw e;
        // Mostrar de novo um app oculto pede o PIN (o servidor exige): o modal pede e tenta outra vez.
        const ok = await confirmar('Mostrar ' + a.nome + '?', 'Para mostrar de novo um app que estava escondido, digite o PIN.', 'Mostrar', fazer, false);
        if (!ok) { botao.disabled = false; return; }
      }
    }
    a.oculto = !a.oculto;
    desenharApps();
  } catch (e) {
    mostrar($('statusApps'), `${a.nome}: ${textoErro(e)}`);
    botao.disabled = false;
  }
}

async function desinstalar(a) {
  const emUso = await tvEmUso();
  const texto = `Remove o app ${a.nome} e os dados dele da TV. Não tem volta.` +
    (emUso ? ` Atenção: a TV está em uso agora (${emUso}).` : '');
  const ok = await confirmar('Desinstalar ' + a.nome + '?', texto, 'Desinstalar',
    () => chamar('POST', '/api/apps/' + encodeURIComponent(a.pacote) + '/desinstalar', {}));
  if (ok) {
    apps = apps.filter((x) => x.pacote !== a.pacote);
    desenharApps();
    mostrar($('statusApps'), `${a.nome} desinstalado.`);
  }
}

// ---------- ações em lote (vários apps de uma vez) ----------

let modoLote = false;
const selecionados = new Set();   // pacotes marcados

function atualizarLote() {
  $('barraLote').hidden = !modoLote;
  $('contagemLote').textContent = `${selecionados.size} selecionado(s)`;
  for (const b of document.querySelectorAll('[data-lote]')) b.disabled = !selecionados.size;
  for (const c of document.querySelectorAll('.marca-lote')) c.closest('.linha-app').classList.toggle('marcada', c.checked);
}

function alternarModoLote(ligar) {
  modoLote = ligar;
  selecionados.clear();
  $('btnSelecionar').textContent = ligar ? 'Cancelar seleção' : 'Selecionar vários';
  desenharApps();
  atualizarLote();
}
$('btnSelecionar').addEventListener('click', () => alternarModoLote(!modoLote));
$('btnSairLote').addEventListener('click', () => alternarModoLote(false));

/**
 * Faz a mesma ação em cada app marcado, um por vez (a TV atende um pedido de cada vez melhor que vários juntos).
 * Uma confirmação só para o lote todo. Se a TV pedir o PIN no meio, o modal pede e repete: os que já foram ficam
 * em "feitos" e não são refeitos. No fim, um aviso com quantos deram certo e quais falharam.
 */
async function fazerLote(acao) {
  // Por que um app marcado fica de fora desta ação (null = entra). Dito no modal, para ninguém achar que sumiu.
  const motivoFora = (a) => {
    if (a.protegido || a.risco === 'essencial') return 'o sistema depende dele';
    if (acao === 'ocultar') return a.oculto ? 'já está escondido' : (!a.podeOcultar ? 'não dá para esconder' : null);
    if (acao === 'mostrar') return a.oculto ? null : 'já aparece';
    if (acao === 'desinstalar') return a.podeDesinstalar ? null : 'veio com a TV (não se desinstala)';
    return null;
  };
  const marcados = apps.filter((a) => selecionados.has(a.pacote));
  const alvo = marcados.filter((a) => !motivoFora(a));
  const fora = marcados.filter((a) => motivoFora(a)).map((a) => `${a.nome} (${motivoFora(a)})`);
  if (!alvo.length) { aviso('Nenhum dos marcados entra nesta ação: ' + fora.join('; ') + '.', 'erro'); return; }
  const nomes = alvo.map((a) => a.nome).join(', ');
  const emUso = acao === 'mostrar' ? '' : await tvEmUso();
  const rotulo = { ocultar: 'Esconder', mostrar: 'Mostrar', parar: 'Parar', desinstalar: 'Desinstalar' }[acao];
  const riscos = alvo.filter((a) => a.risco && a.risco !== 'seguro').map((a) => a.nome);
  const texto = `${rotulo} ${alvo.length} app(s): ${nomes}.` +
    (acao === 'desinstalar' ? ' Remove os apps e os dados deles. Não tem volta.' : '') +
    (riscos.length && acao !== 'mostrar' ? ` Com risco (veja a ficha antes): ${riscos.join(', ')}.` : '') +
    (fora.length ? ` Ficam de fora: ${fora.join('; ')}.` : '') +
    (emUso ? ` A TV está em uso agora (${emUso}).` : '');
  const feitos = new Set();
  const falhas = [];
  const ok = await confirmar(`${rotulo} ${alvo.length} app(s)?`, texto, rotulo, async () => {
    for (const a of alvo) {
      if (feitos.has(a.pacote)) continue;
      const base = '/api/apps/' + encodeURIComponent(a.pacote);
      try {
        if (acao === 'ocultar' || acao === 'mostrar') await chamar('POST', base + '/ocultar', { oculto: acao === 'ocultar' });
        else await chamar('POST', base + '/' + acao, {});
        feitos.add(a.pacote);
      } catch (e) {
        if (e instanceof PrecisaPin) throw e;   // o modal pede o PIN e chama de novo; os feitos são pulados
        feitos.add(a.pacote);
        falhas.push(`${a.nome}: ${textoErro(e)}`);
      }
    }
    return true;
  }, acao === 'desinstalar');   // só desinstalar é vermelho: ocultar, mostrar e parar se desfazem
  // Cancelou no meio (no pedido de PIN, por exemplo) depois de alguns já feitos: a lista tem de mostrar o estado real.
  if (!ok) { if (feitos.size) { aviso(`${rotulo}: ${feitos.size - falhas.length} feito(s) antes de cancelar.`); carregarApps(); } return; }
  const certos = feitos.size - falhas.length;
  aviso(`${rotulo}: ${certos} de ${alvo.length} feito(s).` + (falhas.length ? ' Falhou: ' + falhas.join('; ') : ''), falhas.length ? 'erro' : 'ok');
  alternarModoLote(false);
  carregarApps();   // estado real da TV (oculto, desinstalado) em vez de adivinhar
}
for (const b of document.querySelectorAll('[data-lote]')) b.addEventListener('click', () => fazerLote(b.dataset.lote));

// ---------- backup ----------

$('arquivoBackup').addEventListener('change', async (ev) => {
  const arquivo = ev.target.files[0];
  ev.target.value = '';
  if (!arquivo) return;
  const status = $('statusBackup');
  let texto;
  try {
    texto = await arquivo.text();
    JSON.parse(texto);   // confere antes de mandar; o launcher confere tudo de novo
  } catch (e) {
    mostrar(status, 'Esse arquivo não é um backup válido (JSON).');
    return;
  }
  const emUso = await tvEmUso();
  // Backup completo: vem trancado (CofreBackup.kt); vai com a senha para a rota própria.
  if (JSON.parse(texto).tipo === 'tv-launcher-backup-cifrado') {
    const senha = $('senhaRestaurar').value;
    if (!senha) { mostrar(status, 'Esse é um backup completo: escreva a senha dele no campo abaixo e escolha o arquivo de novo.'); return; }
    const rc = await confirmar('Restaurar backup completo?',
      `Substitui as configurações, as contas de TV ao vivo, o PIN, o Tailscale e os logins do conector pelos de "${arquivo.name}" ` +
      'e reinicia o Sofaly na TV.' + (emUso ? ` Atenção: a TV está em uso agora (${emUso}).` : ''),
      'Restaurar', () => chamar('POST', '/api/backup/completo/restaurar', { senha, arquivo: texto }));
    $('senhaRestaurar').value = '';
    if (!rc) return;
    mostrar(status, `Restaurado (${rc.chaves} configurações). O Sofaly está reiniciando…`);
    esperarVoltar(status);
    return;
  }
  const r = await confirmar('Restaurar backup?',
    `Substitui as configurações do Sofaly pelas de "${arquivo.name}" e reinicia o Sofaly na TV (a tela pisca).` +
    (emUso ? ` Atenção: a TV está em uso agora (${emUso}).` : ''),
    'Restaurar', () => chamar('POST', '/api/backup/restaurar', undefined, texto));
  if (!r) return;
  mostrar(status, `Restaurado (${r.chaves} configurações). O Sofaly está reiniciando…`);
  esperarVoltar(status);
});

/** Depois de restaurar, o launcher reinicia: espera o painel responder de novo e pede o PIN (as sessões caem). */
function esperarVoltar(status) {
  let tentativas = 0, acabou = false;
  const t = setInterval(async () => {
    if (acabou) return;
    const minha = ++tentativas;
    try {
      // Prazo menor que o intervalo: com a TV meio de pé (aceita a conexão e não responde), os pedidos não se acumulam.
      const r = await fetch('/api/estado', { cache: 'no-store', signal: prazo(1900) });
      if (r.ok && !acabou) { acabou = true; clearInterval(t); mostrarEntrar('Backup restaurado e Sofaly reiniciado. Entre de novo com o PIN.'); return; }
    } catch (e) { /* ainda reiniciando */ }
    // Conta também resposta de erro (ex.: 503 enquanto sobe), não só a falta de resposta: senão esperava para sempre.
    if (minha > 30 && !acabou) { acabou = true; clearInterval(t); mostrar(status, 'O Sofaly não voltou em 1 min. Confira a TV.'); }
  }, 2000);
}

/** Baixa um arquivo pelo chamar() (que explica sessão expirada e "não existe" em português) e salva pelo navegador. */
async function baixar(caminho, nome, status) {
  mostrar(status, '');
  try {
    let resp;
    try { resp = await fetch(caminho, { credentials: 'same-origin', cache: 'no-store' }); } catch (e) { throw new Error('Não consegui falar com a TV.'); }
    if (resp.status === 401) { mostrarEntrar('Sessão expirada: entre de novo.'); return; }
    if (!resp.ok) { const d = await resp.json().catch(() => ({})); throw new Error(erroAmigavel(resp.status, d.erro)); }
    const url = URL.createObjectURL(await resp.blob());
    const a = document.createElement('a');
    a.href = url; a.download = nome;
    document.body.appendChild(a); a.click(); a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 10000);
  } catch (e) {
    mostrar(status, textoErro(e));
  }
}
$('btnBaixar').addEventListener('click', () => baixar('/api/backup', 'launcher-backup.json', $('statusBaixar')));
// ---------- convites: família e visita de um dia (elevação 18.1; PainelWeb "/api/papeis") ----------
const NOMES_PAPEL = { familia: 'Família', convidado: 'Visita de um dia' };
async function carregarConvites() {
  const lista = $('listaConvites');
  let r;
  const vale = novoPedido('convites');
  try { r = await chamar('GET', '/api/papeis'); } catch (e) { if (vale()) mostrar($('statusConvites'), textoErro(e)); return; }
  if (!vale()) return;
  lista.replaceChildren();
  const convites = (r && r.convites) || [];
  if (!convites.length) { const p = document.createElement('p'); p.className = 'aviso'; p.textContent = 'Nenhum convite ativo.'; lista.append(p); return; }
  for (const c of convites) {
    const linha = document.createElement('div'); linha.className = 'linha-registro';
    const t = document.createElement('strong'); t.textContent = NOMES_PAPEL[c.papel] || c.papel;
    const d = document.createElement('span');
    d.textContent = c.vence ? 'Convite vence em ' + new Date(c.vence).toLocaleString(undefined, { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' })
      : 'Convite criado em ' + new Date(c.criado).toLocaleDateString();
    const b = document.createElement('button'); b.type = 'button'; b.className = 'botao-secundario'; b.textContent = 'Revogar';
    b.addEventListener('click', async () => {
      const ok = await confirmar('Revogar convite?', 'Quem entrou por convite sai do painel agora.', 'Revogar',
        () => chamar('POST', '/api/papeis/revogar', { id: c.id }));
      if (ok) carregarConvites();
    });
    linha.append(t, d, b);
    lista.append(linha);
  }
}
document.addEventListener('aba', (ev) => { if (ev.detail === 'remoto' && document.body.dataset.papel === 'dono') carregarConvites(); });
// ---------- celulares pareados (item 9; PainelWeb "/api/aparelhos"): o app do celular entra sem o PIN ----------
async function carregarCelulares() {
  const lista = $('listaCelulares');
  let r;
  const vale = novoPedido('celulares');
  try { r = await chamar('GET', '/api/aparelhos'); } catch (e) { if (vale()) mostrar($('statusCelulares'), textoErro(e)); return; }
  if (!vale()) return;
  lista.replaceChildren();
  const aparelhos = (r && r.aparelhos) || [];
  if (!aparelhos.length) { const p = document.createElement('p'); p.className = 'aviso'; p.textContent = 'Nenhum celular com acesso.'; lista.append(p); return; }
  for (const a of aparelhos) {
    const linha = document.createElement('div'); linha.className = 'linha-registro';
    const t = document.createElement('strong'); t.textContent = a.nome;   // textContent: o nome vem do celular, nunca vira HTML
    const d = document.createElement('span');
    if (a.uso) {
      const rot = document.createElement('span'); rot.textContent = 'Último uso';
      d.append(rot, ': ' + new Date(a.uso).toLocaleString(undefined, { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }));
    }
    // Relay do api.sofaly.tv (decisão A): Revogar também corta as teclas e o texto que este celular manda de fora.
    if (a.fora) {
      const f = document.createElement('span'); f.textContent = 'Controla a TV de fora de casa';
      if (a.uso) d.append(' · ');
      d.append(f);
    }
    const b = document.createElement('button'); b.type = 'button'; b.className = 'botao-secundario'; b.textContent = 'Revogar';
    b.addEventListener('click', async () => {
      const ok = await confirmar('Revogar o acesso deste celular?', 'Ele sai do painel e só volta lendo o QR da TV.', 'Revogar',
        () => chamar('POST', '/api/aparelhos/revogar', { id: a.id }));
      if (ok) carregarCelulares();
    });
    linha.append(t, d, b);
    lista.append(linha);
  }
}
document.addEventListener('aba', (ev) => { if (ev.detail === 'remoto' && document.body.dataset.papel === 'dono') carregarCelulares(); });
async function criarConvite(papel) {
  const r = await confirmar('Criar convite?', papel === 'convidado'
    ? 'Quem abrir o link usa o controle remoto e abre apps até amanhã neste horário.'
    : 'Quem abrir o link usa o controle remoto, abre apps e manda recados e fotos, até você revogar.',
    'Criar', () => chamar('POST', '/api/papeis/convite', { papel }));
  if (!r) return;
  imagemDeBase64($('qrConvite'), r.qr);   // blob:, a CSP não deixa data: (item 343)
  $('linkConvite').textContent = r.link;
  $('mostraConvite').hidden = false;
  carregarConvites();
}
$('btnConviteFamilia').addEventListener('click', () => criarConvite('familia'));
$('btnConviteVisita').addEventListener('click', () => criarConvite('convidado'));
$('btnCopiarConvite').addEventListener('click', async () => {
  try { await navigator.clipboard.writeText($('linkConvite').textContent); mostrar($('statusConvites'), 'Link copiado.'); }
  catch (e) { mostrar($('statusConvites'), 'Não deu para copiar: selecione o link e copie.'); }
});
$('btnFecharConvite').addEventListener('click', () => {
  $('mostraConvite').hidden = true; soltarImagem($('qrConvite')); $('linkConvite').textContent = '';
});

// ---------- chave de recuperação do backup (elevação 19.6; PainelWeb "/api/backup/recuperacao") ----------
async function carregarRecuperacao() {
  try {
    const r = await chamar('GET', '/api/backup/recuperacao');
    $('estadoRecuperacao').textContent = r.tem
      ? `Chave criada em ${new Date(r.criadaEm).toLocaleDateString()} (digital ${r.digital}).` : 'Nenhuma chave criada.';
    $('btnCriarRecuperacao').textContent = r.tem ? 'Criar uma chave nova' : 'Criar chave de recuperação';
    $('btnApagarRecuperacao').hidden = !r.tem;
  } catch (e) { $('estadoRecuperacao').textContent = textoErro(e); }
}
document.addEventListener('aba', (ev) => { if (ev.detail === 'backup') carregarRecuperacao(); });

$('btnCriarRecuperacao').addEventListener('click', async () => {
  const nova = !$('btnApagarRecuperacao').hidden;
  const r = await confirmar('Criar chave de recuperação?',
    (nova ? 'A chave antiga deixa de valer para os backups NOVOS (os já feitos continuam abrindo com ela). ' : '') +
    'A chave aparece uma vez só, nesta tela.',
    'Criar', () => chamar('POST', '/api/backup/recuperacao', {}));
  if (!r) return;
  imagemDeBase64($('qrRecuperacao'), r.qr);   // blob:, a CSP não deixa data: (item 377)
  $('codigoRecuperacao').textContent = r.codigo;
  $('mostraRecuperacao').hidden = false;
  carregarRecuperacao();
});
function fecharRecuperacao() {
  // Some da tela e da memória da página: o código não fica em lugar nenhum depois de fechado.
  $('mostraRecuperacao').hidden = true;
  soltarImagem($('qrRecuperacao'));
  $('codigoRecuperacao').textContent = '';
}
$('btnFecharRecuperacao').addEventListener('click', fecharRecuperacao);
document.addEventListener('aba', () => { if (paginaAtual !== 'sistema') { fecharRecuperacao(); pararQrRestaurar(); } });
$('btnImprimirRecuperacao').addEventListener('click', () => {
  document.body.classList.add('imprimindo-recuperacao');
  window.print();
  document.body.classList.remove('imprimindo-recuperacao');
});
$('btnApagarRecuperacao').addEventListener('click', async () => {
  const r = await confirmar('Esquecer a chave?', 'Backups novos voltam a abrir só com a senha.', 'Esquecer a chave',
    () => chamar('POST', '/api/backup/recuperacao', { apagar: true }));
  if (r) { fecharRecuperacao(); carregarRecuperacao(); }
});

// Restaurar: o celular lê o QR impresso e põe o código no campo da senha (o leitor de QR é o do addons.js).
let qrRestaurarFluxo = null;
function pararQrRestaurar() {
  largarMidia('qrRestaurar');
  if (qrRestaurarFluxo) { qrRestaurarFluxo.getTracks().forEach((t) => t.stop()); qrRestaurarFluxo = null; }
  $('videoQrRestaurar').srcObject = null;
  $('qrRestaurar').hidden = true;
}
$('btnFecharQrRestaurar').addEventListener('click', pararQrRestaurar);
$('btnLerRecuperacao').addEventListener('click', async () => {
  const status = $('statusBackup');
  if (!window.isSecureContext || !navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
    mostrar(status, 'Para ler QR, abra o painel pelo endereço https (porta 8444). No http o navegador não libera a câmera.');
    return;
  }
  pararQrRestaurar();   // segundo toque: a câmera do primeiro não fica ligada sem dono
  let fluxo;
  try { fluxo = await abrirMidia('qrRestaurar', { video: { facingMode: 'environment' }, audio: false }); }
  catch (e) { mostrar(status, 'Não consegui abrir a câmera. Confira se o navegador tem permissão para usá-la.'); return; }
  if (!fluxo) return;
  qrRestaurarFluxo = fluxo;
  const video = $('videoQrRestaurar');
  $('qrRestaurar').hidden = false;
  video.srcObject = qrRestaurarFluxo;
  await video.play().catch(() => {});
  let ler;
  try { ler = await leitorQr(video); } catch (e) { pararQrRestaurar(); mostrar(status, textoErro(e)); return; }
  const passo = async () => {
    if (qrRestaurarFluxo !== fluxo) return;
    let texto = '';
    try { texto = await ler(); } catch (e) { texto = ''; }
    if (/^SOFALY-[0-9A-Z-]{40,}$/.test(texto.trim().toUpperCase())) {
      pararQrRestaurar();
      $('senhaRestaurar').value = texto.trim();
      mostrar(status, 'Chave de recuperação lida.');
      return;
    }
    setTimeout(passo, 250);
  };
  passo();
});

// ---------- levar para uma TV nova (elevação 19.7; PainelWeb "/api/mudar/enviar", MudarDeTv.kt) ----------
let qrMudarFluxo = null;
function pararQrMudar() {
  largarMidia('qrMudar');
  if (qrMudarFluxo) { qrMudarFluxo.getTracks().forEach((t) => t.stop()); qrMudarFluxo = null; }
  $('videoQrMudarTv').srcObject = null;
  $('qrMudarTv').hidden = true;
}
$('btnFecharQrMudarTv').addEventListener('click', pararQrMudar);
document.addEventListener('aba', () => { if (paginaAtual !== 'sistema') pararQrMudar(); });
// Painel escondido (outro app por cima, tela apagada): câmera esquecida aberta não fica, como no microfone e no QR de addon.
document.addEventListener('visibilitychange', () => { if (document.hidden) { pararQrRestaurar(); pararQrMudar(); } });
$('btnLerMudarTv').addEventListener('click', async () => {
  const status = $('statusMudarTv');
  if (!window.isSecureContext || !navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
    mostrar(status, 'Para ler QR, abra o painel pelo endereço https (porta 8444). No http o navegador não libera a câmera.');
    return;
  }
  pararQrMudar();
  let fluxo;
  try { fluxo = await abrirMidia('qrMudar', { video: { facingMode: 'environment' }, audio: false }); }
  catch (e) { mostrar(status, 'Não consegui abrir a câmera. Confira se o navegador tem permissão para usá-la.'); return; }
  if (!fluxo) return;
  qrMudarFluxo = fluxo;
  const video = $('videoQrMudarTv');
  $('qrMudarTv').hidden = false;
  video.srcObject = qrMudarFluxo;
  await video.play().catch(() => {});
  let ler;
  try { ler = await leitorQr(video); } catch (e) { pararQrMudar(); mostrar(status, textoErro(e)); return; }
  const passo = async () => {
    if (qrMudarFluxo !== fluxo) return;
    let texto = '';
    try { texto = await ler(); } catch (e) { texto = ''; }
    // Só o QR da tela "Trazer de outra TV" ("SOFALY-TV <ip>:<porta> <código>"); outro QR é ignorado.
    if (/^SOFALY-TV \S+ [0-9A-Z-]{16,}$/.test(texto.trim().toUpperCase())) {
      pararQrMudar();
      $('codigoMudarTv').value = texto.trim();
      mostrar(status, 'QR da TV nova lido.');
      return;
    }
    setTimeout(passo, 250);
  };
  passo();
});
$('btnEnviarMudarTv').addEventListener('click', async () => {
  const status = $('statusMudarTv');
  const codigo = $('codigoMudarTv').value.trim();
  if (codigo.length < 20) { mostrar(status, 'Digite o endereço e o código que aparecem na TV nova.'); return; }
  mostrar(status, '');
  // Leva os segredos da casa para outro aparelho: a TV pede o PIN de novo (como baixar o backup completo).
  const r = await confirmar('Levar tudo para a TV nova?',
    'Vão as configurações, o PIN, os canais e as contas desta TV, cifrados só para aquela TV. Esta TV continua como está.',
    'Enviar', () => chamar('POST', '/api/mudar/enviar', { codigo }), false);
  if (r) { $('codigoMudarTv').value = ''; mostrar(status, 'Pronto: a TV nova recebeu tudo e está reiniciando.'); }
});

$('btnBaixarCompleto').addEventListener('click', async () => {
  const status = $('statusBaixarCompleto');
  const senha = $('senhaBackupCompleto').value;
  if (senha.length < 12) { mostrar(status, 'Escolha uma senha com 12 ou mais caracteres.'); return; }
  mostrar(status, '');
  // Leva segredos: a TV pede o PIN de novo. O pedido é POST (a senha vai no corpo, nunca no endereço).
  const r = await confirmar('Baixar backup completo?',
    'O arquivo leva senhas e acessos, trancados com a senha que você escolheu. Guarde a senha: sem ela não dá para restaurar.',
    'Baixar', async () => {
      let resp;
      try {
        resp = await fetch('/api/backup/completo', { method: 'POST', credentials: 'same-origin', cache: 'no-store',
          headers: { 'X-Painel': '1', 'Content-Type': 'application/json' }, body: JSON.stringify({ senha }) });
      } catch (e) { throw new Error('Não consegui falar com a TV.'); }
      if (!resp.ok) {
        const d = await resp.json().catch(() => ({}));
        if (resp.status === 403 && d.precisaPin) throw new PrecisaPin(d.erro);
        if (resp.status === 401) { mostrarEntrar('Sessão expirada: entre de novo.'); throw new Error('Sessão expirada.'); }
        throw new Error(erroAmigavel(resp.status, d.erro));
      }
      const url = URL.createObjectURL(await resp.blob());
      const a = document.createElement('a');
      a.href = url; a.download = 'launcher-backup-completo.json';
      document.body.appendChild(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 10000);
      return { ok: true };
    });
  if (r) { $('senhaBackupCompleto').value = ''; mostrar(status, 'Baixado. Guarde o arquivo e a senha em lugares diferentes.'); }
});
$('btnBaixarAnterior').addEventListener('click', () => baixar('/api/backup/anterior', 'launcher-antes-de-restaurar.json', $('statusBackup')));

// ---------- cópias automáticas (BackupAutomatico.kt) ----------

/** "backup-20261105.json" -> "05/11/2026". */
function diaDaCopia(nome) {
  const m = /^backup-(\d{4})(\d{2})(\d{2})\.json$/.exec(nome);
  return m ? `${m[3]}/${m[2]}/${m[1]}` : nome;
}

async function carregarCopias() {
  const lista = $('listaCopias');
  const status = $('statusCopias');
  const atual = novoPedido('copias');
  let r;
  try { r = await chamar('GET', '/api/backup/automaticos'); } catch (e) { if (atual()) { lista.replaceChildren(); mostrar(status, textoErro(e)); } return; }
  if (!atual()) return;   // outra carga começou depois desta: a dela vale (item 379, linhas dobradas)
  if (faltaLista(r, 'copias')) { lista.replaceChildren(); mostrar(status, textoErro(RESPOSTA_INCOMPLETA())); return; }
  mostrar(status, '');
  const linhas = [];
  if (!r.copias.length) mostrar(status, 'Nenhuma cópia ainda: a primeira sai quando a HOME abrir.');
  for (const c of r.copias) {
    const linha = document.createElement('div');
    linha.className = 'linha-registro';
    const dia = document.createElement('span');
    dia.className = 'quando';
    dia.textContent = `${diaDaCopia(c.nome)} · ${Math.max(1, Math.round(c.tamanho / 1024))} KB`;
    const baixarBtn = document.createElement('button');
    baixarBtn.type = 'button'; baixarBtn.className = 'link'; baixarBtn.textContent = 'baixar';
    baixarBtn.addEventListener('click', () => baixar(`/api/backup/automatico?nome=${encodeURIComponent(c.nome)}`, `launcher-${c.nome}`, status));
    const voltarBtn = document.createElement('button');
    voltarBtn.type = 'button'; voltarBtn.className = 'link'; voltarBtn.textContent = 'voltar a este dia';
    voltarBtn.addEventListener('click', async () => {
      const emUso = await tvEmUso();
      const ok = await confirmar('Voltar as configurações?',
        `Substitui as configurações do Sofaly pelas de ${diaDaCopia(c.nome)} e reinicia o Sofaly na TV (a tela pisca).` +
        (emUso ? ` Atenção: a TV está em uso agora (${emUso}).` : ''),
        'Voltar', () => chamar('POST', `/api/backup/automatico/restaurar?nome=${encodeURIComponent(c.nome)}`));
      if (!ok) return;
      mostrar(status, `Restaurado (${ok.chaves} configurações). O Sofaly está reiniciando…`);
      esperarVoltar(status);
    });
    linha.append(dia, ' ', baixarBtn, ' · ', voltarBtn);
    linhas.push(linha);
  }
  lista.replaceChildren(...linhas);
}

// ---------- backup noturno cifrado (BackupNoturno.kt) ----------

/** 210 -> "03:30" (minuto do dia, como o <input type="time"> espera). */
function hhmmDoMinuto(m) { return `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`; }

/** "onetv-backup-20261110.json" -> "10/11/2026"; outro formato fica como veio. */
function diaDaCopiaNoturna(nome) {
  const m = /(\d{4})(\d{2})(\d{2})/.exec(nome);
  return m ? `${m[3]}/${m[2]}/${m[1]}` : nome;
}

let estadoNoturno = null;   // o último estado lido: o <select> volta para ele se a troca for cancelada

function desenharNoturno(r) {
  novoPedido('noturno');   // uma leitura mais velha que ainda está no ar não desenha por cima (como em desenharMcp)
  estadoNoturno = r;
  // Em pedaços (um nó de texto cada), para o tradutor alcançar cada um: numa frase só, "Ligado" ficava em português.
  $('estadoNoturno').replaceChildren(...(!r.temSenha ? ['Desligado: defina a senha primeiro.']
    : [r.ligado ? 'Ligado' : 'Desligado', ' · ', 'senha definida', ' · ', 'última vez:', ' ', r.ultimo || 'nunca']));
  $('contasNoturno').hidden = !r.contasIlegiveis;
  $('chkNoturnoLigado').checked = r.ligado;
  $('chkNoturnoLigado').disabled = !r.temSenha;   // ligar sem senha a TV recusa: nem deixa marcar
  $('horaNoturno').value = hhmmDoMinuto(r.minutoDoDia);
  // As opções vêm da TV: "só na TV", pendrive e cada pasta de rede cadastrada em Mídias na rede.
  const sel = $('destinoNoturno');
  sel.replaceChildren();
  const opcoes = [['', 'Nenhuma (só na TV)'], ['pendrive', 'Pendrive'], ...r.nas.map((n) => [n.valor, `Pasta da rede: ${n.nome}`])];
  // Google Drive só aparece com a conta conectada na TV (Configurações > Backup automático > Conta do Google Drive).
  if (r.drive) opcoes.push(['drive', `Google Drive (${r.drive})`]);
  // OneDrive, Dropbox e Box cadastrados em Na rede (o nome já vem pronto: "Dropbox · Ana").
  for (const n of r.nuvens || []) opcoes.push([n.valor, n.nome]);
  // Destino gravado que não está mais na lista (pasta apagada): aparece com o rótulo da TV, para não sumir calado.
  if (!opcoes.some(([v]) => v === r.destino)) opcoes.push([r.destino, r.destinoRotulo]);
  for (const [valor, rotulo] of opcoes) {
    const o = document.createElement('option');
    o.value = valor; o.textContent = rotulo; o.selected = valor === r.destino;
    sel.appendChild(o);
  }
  desenharDriveConta(r);
  const lista = $('listaNoturno');
  lista.replaceChildren();
  for (const c of r.copias) {
    const linha = document.createElement('div');
    linha.className = 'linha-registro';
    const q = document.createElement('span');
    q.className = 'quando';
    q.textContent = `${diaDaCopiaNoturna(c.nome)} · ${Math.max(1, Math.round(c.tamanho / 1024))} KB`;
    // Achado 24 (03/12/2026): as cópias da TV só eram listadas. Baixar e restaurar pedem o PIN de novo (levam os
    // segredos da casa); restaurar é o mesmo caminho do Google Drive, com a senha do backup noturno.
    const baixarBtn = document.createElement('button');
    baixarBtn.type = 'button'; baixarBtn.className = 'link'; baixarBtn.textContent = 'baixar';
    baixarBtn.addEventListener('click', () => baixarCopiaNoturna(c));
    const voltar = document.createElement('button');
    voltar.type = 'button'; voltar.className = 'link'; voltar.textContent = 'restaurar';
    voltar.addEventListener('click', () => restaurarCopiaNoturna(c));
    linha.append(q, ' ', c.nome, ' ', baixarBtn, ' · ', voltar);
    lista.appendChild(linha);
  }
  $('senhaNoturnoRestaurar').hidden = !r.copias.length;
}

/** Baixa uma cópia trancada guardada na TV (GET; o confirmar pede o PIN de novo quando a TV responde precisaPin). */
async function baixarCopiaNoturna(c) {
  const status = $('statusNoturno');
  mostrar(status, '');
  const r = await confirmar('Baixar esta cópia?',
    'A cópia leva senhas e acessos, trancados com a senha do backup noturno: sem ela o arquivo não abre.',
    'Baixar', async () => {
      let resp;
      try {
        resp = await fetch(`/api/backup/noturno/copia?nome=${encodeURIComponent(c.nome)}`, { credentials: 'same-origin', cache: 'no-store' });
      } catch (e) { throw new Error('Não consegui falar com a TV.'); }
      if (!resp.ok) {
        const d = await resp.json().catch(() => ({}));
        if (resp.status === 403 && d.precisaPin) throw new PrecisaPin(d.erro);
        if (resp.status === 401) { mostrarEntrar('Sessão expirada: entre de novo.'); throw new Error('Sessão expirada.'); }
        throw new Error(erroAmigavel(resp.status, d.erro));
      }
      const url = URL.createObjectURL(await resp.blob());
      const a = document.createElement('a');
      a.href = url; a.download = c.nome;
      document.body.appendChild(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 10000);
      return { ok: true };
    }, false);
  if (r) mostrar(status, 'Baixado. Guarde o arquivo e a senha em lugares diferentes.');
}

/** Restaura uma cópia guardada na TV: senha do backup noturno + PIN de novo, como "Restaurar do Google Drive". */
async function restaurarCopiaNoturna(c) {
  const status = $('statusNoturno');
  const campo = $('senhaNoturnoRestaurar');
  const senha = campo.value;
  if (senha.length < 8) { mostrar(status, 'Digite a senha do backup noturno (8 ou mais caracteres).'); campo.focus(); return; }
  const emUso = await tvEmUso();
  const ok = await confirmar('Restaurar uma cópia desta TV?',
    `Substitui as configurações do Sofaly pelas da cópia de ${diaDaCopiaNoturna(c.nome)} e reinicia o Sofaly na TV (a tela pisca).` +
    (emUso ? ` Atenção: a TV está em uso agora (${emUso}).` : ''),
    'Restaurar', () => chamar('POST', '/api/backup/noturno/restaurar', { nome: c.nome, senha }));
  if (!ok) return;
  campo.value = '';
  mostrar(status, `Restaurado (${ok.chaves} configurações). O Sofaly está reiniciando…`);
  esperarVoltar(status);
}

async function carregarNoturno() {
  mostrar($('statusNoturno'), '');
  const atual = novoPedido('noturno');
  try { const r = await chamar('GET', '/api/backup/noturno'); if (atual()) desenharNoturno(r); }
  catch (e) { if (atual()) mostrar($('statusNoturno'), textoErro(e)); }
}

/** Grava um campo (ligado, horário) direto: não pedem o PIN de novo. */
async function gravarNoturno(campos, ok) {
  try { desenharNoturno(await chamar('POST', '/api/backup/noturno/config', campos)); aviso(ok, 'ok'); }
  catch (e) { mostrar($('statusNoturno'), textoErro(e)); carregarNoturno(); }
}

$('chkNoturnoLigado').addEventListener('change', () => {
  const sim = $('chkNoturnoLigado').checked;
  gravarNoturno({ ligado: sim }, sim ? 'Backup noturno ligado.' : 'Backup noturno desligado.');
});
$('horaNoturno').addEventListener('change', () => {
  const [h, m] = ($('horaNoturno').value || '').split(':').map(Number);
  if (!Number.isInteger(h) || !Number.isInteger(m)) return;
  gravarNoturno({ minutoDoDia: h * 60 + m }, `Horário gravado: ${$('horaNoturno').value}.`);
});
$('destinoNoturno').addEventListener('change', async () => {
  const sel = $('destinoNoturno');
  const rotulo = sel.options[sel.selectedIndex].textContent;
  // Destino pede o PIN de novo: o confirmar() mostra o campo do PIN quando a TV pede.
  const r = await confirmar('Trocar a cópia extra?', `As próximas cópias noturnas vão também para: ${rotulo}.`,
    'Trocar', () => chamar('POST', '/api/backup/noturno/config', { destino: sel.value }), false);
  if (r) { desenharNoturno(r); aviso('Cópia extra trocada.', 'ok'); } else if (estadoNoturno) desenharNoturno(estadoNoturno);
});
$('btnSenhaNoturno').addEventListener('click', async () => {
  const status = $('statusNoturno');
  const senha = $('senhaNoturno').value;
  if (senha.length < 12) { mostrar(status, 'Escolha uma senha com 12 ou mais caracteres.'); return; }
  mostrar(status, '');
  const r = await confirmar('Guardar a senha do backup noturno?',
    'As próximas cópias saem trancadas com esta senha. Anote-a: sem ela não dá para restaurar.',
    'Guardar', () => chamar('POST', '/api/backup/noturno/config', { senha }), false);
  if (!r) return;
  $('senhaNoturno').value = '';   // a senha não fica na tela (e a TV nunca a devolve)
  desenharNoturno(r);
  aviso('Senha guardada. Guarde-a num lugar seguro.', 'ok');
});
$('btnNoturnoAgora').addEventListener('click', async () => {
  const b = $('btnNoturnoAgora');
  const status = $('statusNoturno');
  b.disabled = true;
  mostrar(status, 'Fazendo o backup… (com cópia na rede pode levar até 1 min)');
  try {
    const r = await chamar('POST', '/api/backup/noturno/agora');
    desenharNoturno(r);
    mostrar(status, r.resultado ? `Resultado: ${r.resultado}` : 'Ainda rodando na TV: o resultado aparece em "última vez" daqui a pouco.');
  } catch (e) { mostrar(status, textoErro(e)); }
  b.disabled = false;
});

// ---------- conta do Google Drive (DriveBackup.kt): o mesmo login por código da tela da TV ----------

function desenharDriveConta(r) {
  $('driveConta').textContent = r.drive || (r.google ? 'não conectada' : 'falta o login Google da TV (Acesso remoto › Login pela conta Google)');
  $('btnDriveConectar').hidden = !!r.drive || !r.google;
  $('btnDriveDesconectar').hidden = !r.drive;
  $('cartaoDriveRestaurar').hidden = !r.drive;
}

let timerDrive = null;
let qrDriveAtual = null;
/** Mostra o código enquanto o Google espera; termina sozinho quando a pessoa conclui no celular (ou o código vence). */
function desenharDriveLogin(l) {
  clearTimeout(timerDrive);
  const esperando = l.estado === 'esperando';
  $('driveLogin').hidden = !esperando;
  if (esperando) {
    $('driveCodigo').textContent = l.codigo;
    $('driveUrl').textContent = l.url.replace(/^https?:\/\//, '');
    $('driveUrl').href = l.url;
    if (l.codigo !== qrDriveAtual) $('driveQr').src = '/api/backup/drive/qr?t=' + Date.now();
    qrDriveAtual = l.codigo;
    // Confere a cada 3 s só com a aba à vista (a consulta renova a sessão do painel).
    if (abaAberta('backup') && document.visibilityState === 'visible') timerDrive = setTimeout(acompanharDrive, 3000);
    return;
  }
  qrDriveAtual = null;
  if (l.estado === 'ok') { aviso(`Google Drive conectado: ${l.email}. Escolha "Google Drive" em Cópia extra.`, 'ok'); carregarNoturno(); }
  else if (l.estado === 'recusado' || l.estado === 'erro') mostrar($('statusNoturno'), `Não conectou: ${l.mensagem}`);
}

async function acompanharDrive() {
  const atual = novoPedido('driveLogin');
  try {
    const l = await chamar('GET', '/api/backup/drive/login');
    if (atual()) desenharDriveLogin(l);
  } catch (e) {
    if (!atual()) return;
    mostrar($('statusNoturno'), textoErro(e));
    // Uma resposta perdida no Wi-Fi não encerra a espera do código.
    if (!$('driveLogin').hidden && abaAberta('backup') && document.visibilityState === 'visible') timerDrive = setTimeout(acompanharDrive, 3000);
  }
}

$('btnDriveConectar').addEventListener('click', async () => {
  mostrar($('statusNoturno'), '');
  // Pede o PIN de novo (quem conecta a conta decide para onde vão as cópias da casa).
  const r = await confirmar('Conectar o Google Drive?',
    'A TV pede um código ao Google. Depois, no celular, você entra com a conta Google da TV e digita o código. As cópias vão para a pasta Sofaly-backup, trancadas com a senha do backup.',
    'Pedir código', () => chamar('POST', '/api/backup/drive/conectar'), false);
  if (r) desenharDriveLogin(r);
});
$('btnDriveCancelar').addEventListener('click', async () => {
  clearTimeout(timerDrive);
  novoPedido('driveLogin');   // a pergunta que está no ar não reabre o quadro cancelado
  $('driveLogin').hidden = true;
  try { desenharNoturno(await chamar('POST', '/api/backup/drive/cancelar')); } catch (e) { mostrar($('statusNoturno'), textoErro(e)); }
});
$('btnDriveDesconectar').addEventListener('click', async () => {
  const r = await confirmar('Desconectar o Google Drive?',
    `A TV deixa de enviar cópias para ${(estadoNoturno || {}).drive || 'a conta'} e o acesso é tirado também no Google. As cópias que já estão no Drive ficam lá.`,
    'Desconectar', () => chamar('POST', '/api/backup/drive/desconectar'));
  if (r) { desenharNoturno(r); aviso('Google Drive desconectado.', 'ok'); }
});

$('btnDriveListar').addEventListener('click', async () => {
  const lista = $('listaDrive');
  const status = $('statusDrive');
  const b = $('btnDriveListar');
  lista.replaceChildren();
  b.disabled = true;
  mostrar(status, 'Perguntando ao Drive…');
  let r;
  try { r = await chamar('GET', '/api/backup/drive/copias'); } catch (e) { mostrar(status, textoErro(e)); b.disabled = false; return; }
  b.disabled = false;
  mostrar(status, r.copias.length ? '' : 'Nenhuma cópia no Drive ainda.');
  for (const c of r.copias) {
    const linha = document.createElement('div');
    linha.className = 'linha-registro';
    const q = document.createElement('span');
    q.className = 'quando';
    q.textContent = `${diaDaCopiaNoturna(c.nome)} · ${Math.max(1, Math.round(c.tamanho / 1024))} KB`;
    const voltar = document.createElement('button');
    voltar.type = 'button'; voltar.className = 'link'; voltar.textContent = 'restaurar';
    voltar.addEventListener('click', async () => {
      const senha = $('senhaDrive').value;
      if (senha.length < 8) { mostrar(status, 'Digite a senha do backup noturno (8 ou mais caracteres).'); $('senhaDrive').focus(); return; }
      const emUso = await tvEmUso();
      const ok = await confirmar('Restaurar do Google Drive?',
        `Substitui as configurações do Sofaly pelas da cópia de ${diaDaCopiaNoturna(c.nome)} e reinicia o Sofaly na TV (a tela pisca).` +
        (emUso ? ` Atenção: a TV está em uso agora (${emUso}).` : ''),
        'Restaurar', () => chamar('POST', '/api/backup/drive/restaurar', { id: c.id, senha }));
      if (!ok) return;
      $('senhaDrive').value = '';
      mostrar(status, `Restaurado (${ok.chaves} configurações). O Sofaly está reiniciando…`);
      esperarVoltar(status);
    });
    linha.append(q, ' ', voltar);
    lista.appendChild(linha);
  }
});

// ---------- Configurações (PainelConfig.kt): as mesmas opções das Configurações da TV ----------

let estadoConfig = null;
function desenharConfig(r) {
  novoPedido('config');   // uma leitura mais velha que ainda está no ar não devolve a chave trocada enquanto isso
  estadoConfig = r;
  const tema = $('cfgTema');
  tema.replaceChildren(...r.temas.map((t) => { const o = document.createElement('option'); o.value = t.valor; o.textContent = t.nome; return o; }));
  tema.value = r.tema;
  $('cfgTamanho').value = String(r.tamanhoTexto);
  $('cfgAnimMundo').value = r.animacaoMundo || 'scene';
  $('cfgAltoContraste').checked = !!r.altoContraste;
  aplicarContraste(r.altoContraste);
  $('cfgChuva').checked = r.avisoChuva;
  $('cfgTemperatura').checked = r.avisoTemperatura !== false;
  $('cfgAudio').value = r.audio;
  $('cfgQuadros').checked = r.taxaQuadros !== false;
  $('cfgOficial').checked = !!r.avisoOficial;
  $('cfgSonsCruz').checked = !!r.sonsCruz;
  $('cfgArteFoco').checked = !!r.arteFoco;
  $('cfgIlhaPlayer').checked = !!r.ilhaPlayer;
  $('cfgCruzQuem').checked = !!r.cruzQuem;
  $('cfgCruzParaVer').checked = !!r.cruzParaVer;
  $('cfgCruzOutros').checked = !!r.cruzOutros;
  $('cfgVoltar2').checked = !!r.voltar2;
  $('cfgLogoAoLigar').checked = r.logoAoLigar !== false;
  $('cfgHospedeTotal').checked = !!r.hospedeTotal;
  $('cfgHospedeRegras').value = r.hospedeRegras || '';
  $('cfgLegFundo').checked = !!r.legendaFundo;
  $('cfgLegAmarela').checked = !!r.legendaAmarela;
  $('cfgVolIgual').checked = !!r.volumeIgual;
  $('cfgVozClara').checked = !!r.vozClara;
  $('cfgProtetor').value = String(r.protetorMs);
  $('cfgVidro').value = r.vidroDescanso ? '1' : '0';
  $('cfgHoraDescanso').value = r.horaDescanso || 'thin';
  $('cfgCartaoDescanso').value = r.cartaoDescanso || 'line';
  $('cfgIlhaDescanso').value = r.ilhaDescanso || 'card_beside';
  $('cfgModoDescanso').value = r.modoDescanso || 'dim';
  $('cfgComecarDescanso').value = String(r.comecarDescanso != null ? r.comecarDescanso : 1);
  $('cfgIlhaClima').checked = !!r.ilhaClima;
  $('cfgIlhaContagem').checked = !!r.ilhaContagem;
  $('cfgIlhaAmanha').checked = !!r.ilhaAmanha;
  $('cfgRodarFaixa').value = String(r.rodarFaixa != null ? r.rodarFaixa : 15);
  $('cfgSomDormir').value = String(r.somDormir != null ? r.somDormir : 0);
  $('cfgEnergiaWatts').value = String(r.energiaWatts != null ? r.energiaWatts : 0);
  $('cfgEnergiaCentavos').value = String(r.energiaCentavos != null ? r.energiaCentavos : 0);
  soClassicoDescanso();
  $('cfgLugarDescanso').value = r.lugarDescanso || 'top_start';
  $('cfgParental').checked = r.parental;
  $('cfgParentalDet').textContent = `(${r.parentalCanais} canal(is) ou categoria(s) escolhidos)`;
  $('cfgInfantil').checked = r.infantil;
  $('cfgInfantilDet').textContent = `(${r.infantis} categoria(s) infantil(is))`;
  $('cfgIdadeInfantil').value = String(r.idadeInfantil != null ? r.idadeInfantil : -1);
  $('cfgVisita').checked = r.visita;
  $('cfgUnidadeRede').checked = r.unidadeRede;
  $('cfgUnidadeRedeEndereco').textContent = r.unidadeRede ? (r.unidadeRedeEndereco || 'ligue o https (Acesso remoto › Instalar como app)') : 'desligada';
  $('cfgMtpPermitidos').textContent = (r.mtpPermitidos || []).length ? r.mtpPermitidos.join(', ') : 'nenhum ainda';
  $('btnMtpEsquecer').hidden = !(r.mtpPermitidos || []).length;
  $('cfgPinFamiliaEstado').textContent = r.pinFamilia ? 'definido' : 'não definido';
  $('btnApagarPinFamilia').hidden = !r.pinFamilia;
  $('cfgLiberarTudo').checked = r.confirmacoes.liberarTudo;
  const lista = $('cfgConfirmacoes');
  // Ideia 13 (estudo global): a lista é redesenhada a cada troca; sem isto o foco caía no começo da página.
  // Pela chave, não pelo texto: fora do português o aria-label já foi traduzido e não bateria com a.titulo.
  const focoAntes = lista.contains(document.activeElement) ? document.activeElement.dataset.chave : null;
  lista.replaceChildren();
  for (const a of r.confirmacoes.acoes) {
    const linha = document.createElement('div');
    linha.className = 'linha-confirmacao';
    const nome = document.createElement('span');
    nome.textContent = a.titulo;
    nome.title = a.explicacao;
    const sel = document.createElement('select');
    sel.setAttribute('aria-label', a.titulo);
    sel.dataset.chave = a.chave;
    for (const m of a.modos) { const o = document.createElement('option'); o.value = m.valor; o.textContent = m.nome; sel.appendChild(o); }
    sel.value = a.modo;
    sel.disabled = r.confirmacoes.liberarTudo;   // como na TV: com "Liberar tudo", as linhas não valem
    sel.addEventListener('change', () => gravarConfig({ campo: 'confirmacao', acao: a.chave, valor: sel.value }, `${nome.textContent}: ${sel.options[sel.selectedIndex].textContent}.`));   // o texto da tela (já traduzido)
    linha.append(nome, sel);
    lista.appendChild(linha);
    if (focoAntes && focoAntes === a.chave) sel.focus();
  }
}

async function carregarConfig() {
  mostrar($('statusConfig'), '');
  const atual = novoPedido('config');
  try { const r = await chamar('GET', '/api/config'); if (atual()) desenharConfig(r); }
  catch (e) { if (atual()) mostrar($('statusConfig'), textoErro(e)); }
  carregarServicos();
}

/**
 * Erro ao gravar uma opção: em [status] (o do cartão de quem pediu) ou no #statusConfig quando a página dele está aberta.
 * gravarConfig é chamado de várias páginas (Família, Tela e energia, Acesso remoto, Avançado...) e o #statusConfig vive
 * na Tela inicial: escondido, o erro some (Sala 03/12, item 342). Nesse caso vai num aviso, que aparece em qualquer página.
 */
function erroDeConfig(texto, status) {
  const alvo = status || $('statusConfig');
  const pagina = alvo.closest('.painel-aba');
  if (!pagina || !pagina.hidden) mostrar(alvo, texto); else aviso(texto, 'erro');
}

/**
 * Grava um campo. Se a TV pedir o PIN, o confirmar() mostra o campo do PIN; cancelado, a tela volta ao estado gravado.
 * [status]: onde mostrar o erro (o parágrafo do cartão de quem pediu); sem ele, veja erroDeConfig.
 */
async function gravarConfig(corpo, ok, titulo = 'Confirme o PIN', status = null) {
  mostrar($('statusConfig'), '');
  if (status) mostrar(status, '');
  // Estudo do painel (PR 4): opção de liga/desliga ganha "Desfazer" no aviso; as outras seguem com o aviso simples.
  // Rodada v14 (viés #15): escolhas de lista (tema, tamanho do texto, tempo do protetor...) também voltam ao valor de antes.
  // O valor de antes vem do estado já gravado (as chaves têm o mesmo nome do campo); PIN e "esquecer" nunca voltam.
  const SEM_VOLTA = ['atalhos', 'pinFamilia', 'pinPainel', 'mtpEsquecer'];
  const antes = estadoConfig ? estadoConfig[corpo.campo] : undefined;
  const volta = typeof corpo.valor === 'boolean' ? !corpo.valor
    : ((typeof corpo.valor === 'string' || typeof corpo.valor === 'number') && typeof antes === typeof corpo.valor && antes !== corpo.valor ? antes : undefined);
  const feito = () => {
    if (volta !== undefined && !SEM_VOLTA.includes(corpo.campo) && typeof avisoDesfazer === 'function') {
      avisoDesfazer(ok, null, () => gravarConfig({ ...corpo, valor: volta }, ok, titulo));
    } else aviso(ok, 'ok');
    if (typeof desenharAtalhos === 'function' && corpo.campo !== 'atalhos') desenharAtalhos();
  };
  try { desenharConfig(await chamar('POST', '/api/config', corpo)); feito(); return true; }
  catch (e) {
    if (e instanceof PrecisaPin) {
      const r = await confirmar(titulo, 'Esta opção pede o PIN do painel.', 'Confirmar', () => chamar('POST', '/api/config', corpo), false);
      if (r) { desenharConfig(r); feito(); return true; }
    } else erroDeConfig(textoErro(e), status);
    if (estadoConfig) desenharConfig(estadoConfig);
    if (typeof corpo.valor === 'boolean') voltarAtalho(corpo.campo, !corpo.valor);   // shortcuts.js
    return false;
  }
}

$('cfgTema').addEventListener('change', (e) => gravarConfig({ campo: 'tema', valor: e.target.value }, 'Tema trocado.'));
$('cfgAltoContraste').addEventListener('change', (e) => gravarConfig({ campo: 'altoContraste', valor: e.target.checked }, e.target.checked ? 'Alto contraste ligado.' : 'Alto contraste desligado.'));
$('cfgAnimMundo').addEventListener('change', (e) => gravarConfig({ campo: 'animacaoMundo', valor: e.target.value }, 'Animação do mundo trocada.'));
$('cfgTamanho').addEventListener('change', (e) => gravarConfig({ campo: 'tamanhoTexto', valor: Number(e.target.value) }, 'Tamanho do texto gravado (vale ao abrir cada tela).'));
$('cfgChuva').addEventListener('change', (e) => gravarConfig({ campo: 'avisoChuva', valor: e.target.checked }, e.target.checked ? 'Aviso de chuva ligado.' : 'Aviso de chuva desligado.'));
$('cfgQuadros').addEventListener('change', (e) => gravarConfig({ campo: 'taxaQuadros', valor: e.target.checked }, e.target.checked ? 'Taxa de quadros do filme ligada.' : 'Taxa de quadros do filme desligada.'));
$('cfgOficial').addEventListener('change', (e) => gravarConfig({ campo: 'avisoOficial', valor: e.target.checked }, 'Alertas oficiais de tempo: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgSonsCruz').addEventListener('change', (e) => gravarConfig({ campo: 'sonsCruz', valor: e.target.checked }, 'Sons ao navegar: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgArteFoco').addEventListener('change', (e) => gravarConfig({ campo: 'arteFoco', valor: e.target.checked }, 'Arte do item em foco: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgIlhaPlayer').addEventListener('change', (e) => gravarConfig({ campo: 'ilhaPlayer', valor: e.target.checked }, 'Ilha nos vídeos e no rádio: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgCruzQuem').addEventListener('change', (e) => gravarConfig({ campo: 'cruzQuem', valor: e.target.checked }, 'Quem está vendo?: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgCruzParaVer').addEventListener('change', (e) => gravarConfig({ campo: 'cruzParaVer', valor: e.target.checked }, 'Cartão Para ver: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgCruzOutros').addEventListener('change', (e) => gravarConfig({ campo: 'cruzOutros', valor: e.target.checked }, 'Continuar de outros apps: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgVoltar2').addEventListener('change', (e) => gravarConfig({ campo: 'voltar2', valor: e.target.checked }, 'Voltar 2 vezes abre o protetor de tela: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgLogoAoLigar').addEventListener('change', (e) => gravarConfig({ campo: 'logoAoLigar', valor: e.target.checked }, 'Logo ao ligar a TV: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgHospedeTotal').addEventListener('change', (e) => gravarConfig({ campo: 'hospedeTotal', valor: e.target.checked }, 'Limpeza total: ' + (e.target.checked ? 'ligada.' : 'desligada.')));
$('cfgHospedeRegras').addEventListener('change', (e) => gravarConfig({ campo: 'hospedeRegras', valor: e.target.value }, 'Regras da casa gravadas.'));
$('cfgLegFundo').addEventListener('change', (e) => gravarConfig({ campo: 'legendaFundo', valor: e.target.checked }, 'Legenda com fundo preto: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgLegAmarela').addEventListener('change', (e) => gravarConfig({ campo: 'legendaAmarela', valor: e.target.checked }, 'Legenda amarela: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgVolIgual').addEventListener('change', (e) => gravarConfig({ campo: 'volumeIgual', valor: e.target.checked }, 'Volume parecido entre canais: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgVozClara').addEventListener('change', (e) => gravarConfig({ campo: 'vozClara', valor: e.target.checked }, 'Voz mais clara: ' + (e.target.checked ? 'ligado.' : 'desligado.')));
$('cfgTemperatura').addEventListener('change', (e) => gravarConfig({ campo: 'avisoTemperatura', valor: e.target.checked }, e.target.checked ? 'Aviso de calor e frio ligado.' : 'Aviso de calor e frio desligado.'));
$('cfgAudio').addEventListener('change', (e) => gravarConfig({ campo: 'audio', valor: e.target.value }, 'Áudio preferido gravado.'));
$('cfgProtetor').addEventListener('change', (e) => gravarConfig({ campo: 'protetorMs', valor: Number(e.target.value) }, 'Tempo do protetor gravado.'));
$('cfgVidro').addEventListener('change', (e) => gravarConfig({ campo: 'vidroDescanso', valor: e.target.value === '1' }, 'Gravado.'));
$('cfgHoraDescanso').addEventListener('change', (e) => gravarConfig({ campo: 'horaDescanso', valor: e.target.value }, 'Gravado.'));
$('cfgRodarFaixa').addEventListener('change', (e) => gravarConfig({ campo: 'rodarFaixa', valor: Number(e.target.value) }, 'Gravado.'));
$('cfgSomDormir').addEventListener('change', (e) => gravarConfig({ campo: 'somDormir', valor: Number(e.target.value) }, 'Gravado.'));
$('cfgEnergiaWatts').addEventListener('change', (e) => gravarConfig({ campo: 'energiaWatts', valor: Number(e.target.value) || 0 }, 'Consumo da TV gravado.'));
$('cfgEnergiaCentavos').addEventListener('change', (e) => gravarConfig({ campo: 'energiaCentavos', valor: Number(e.target.value) || 0 }, 'Preço da energia gravado.'));
$('cfgCartaoDescanso').addEventListener('change', (e) => gravarConfig({ campo: 'cartaoDescanso', valor: e.target.value }, 'Gravado.'));
// Hora, faixa de baixo e lugar só valem no descanso Clássico: nos jeitos da Ilha as linhas somem (como na TV).
// Como na TV (03/12/2026): na home que escurece vale o "Começar depois de"; no descanso do Android, o tempo do protetor.
// As 3 linhas da ilha útil só valem nos jeitos da ilha.
function soClassicoDescanso() {
  const classico = $('cfgIlhaDescanso').value === 'classic';
  for (const id of ['cfgHoraDescanso', 'cfgCartaoDescanso', 'cfgLugarDescanso', 'cfgVidro']) $(id).closest('label').hidden = !classico;
  for (const id of ['cfgIlhaClima', 'cfgIlhaContagem', 'cfgIlhaAmanha']) $(id).closest('label').hidden = classico;
  const dim = $('cfgModoDescanso').value === 'dim';
  $('cfgComecarDescanso').closest('label').hidden = !dim;
  $('cfgProtetor').closest('label').hidden = dim;
}
$('cfgModoDescanso').addEventListener('change', (e) => { soClassicoDescanso(); gravarConfig({ campo: 'modoDescanso', valor: e.target.value }, 'Gravado.'); });
$('cfgComecarDescanso').addEventListener('change', (e) => gravarConfig({ campo: 'comecarDescanso', valor: Number(e.target.value) }, 'Gravado.'));
for (const [id, campo] of [['cfgIlhaClima', 'ilhaClima'], ['cfgIlhaContagem', 'ilhaContagem'], ['cfgIlhaAmanha', 'ilhaAmanha']])
  $(id).addEventListener('change', (e) => gravarConfig({ campo, valor: e.target.checked }, 'Gravado.'));
$('cfgIlhaDescanso').addEventListener('change', (e) => { soClassicoDescanso(); gravarConfig({ campo: 'ilhaDescanso', valor: e.target.value }, 'Gravado.'); });
$('cfgLugarDescanso').addEventListener('change', (e) => gravarConfig({ campo: 'lugarDescanso', valor: e.target.value }, 'Gravado.'));
$('cfgParental').addEventListener('change', (e) => gravarConfig({ campo: 'parental', valor: e.target.checked }, e.target.checked ? 'Controle parental ligado.' : 'Controle parental desligado.'));
$('cfgIdadeInfantil').addEventListener('change', (e) => gravarConfig({ campo: 'idadeInfantil', valor: Number(e.target.value) },
  'Idade do modo infantil gravada. Filmes e séries com classificação até ela aparecem; os sem classificação, só nas categorias infantis.', 'Confirme o PIN'));
$('cfgInfantil').addEventListener('change', (e) => gravarConfig({ campo: 'infantil', valor: e.target.checked }, e.target.checked ? 'Modo infantil ligado.' : 'Modo infantil desligado.'));
$('cfgVisita').addEventListener('change', (e) => gravarConfig({ campo: 'visita', valor: e.target.checked }, e.target.checked ? 'Modo visita ligado.' : 'Modo visita desligado.'));
$('cfgUnidadeRede').addEventListener('change', (e) => gravarConfig({ campo: 'unidadeRede', valor: e.target.checked }, e.target.checked ? 'Unidade de rede ligada.' : 'Unidade de rede desligada.'));
$('btnMtpEsquecer').addEventListener('click', () => gravarConfig({ campo: 'mtpEsquecer', valor: true }, 'Computadores esquecidos: cada um pergunta de novo na TV.'));
$('cfgLiberarTudo').addEventListener('change', (e) => gravarConfig({ campo: 'liberarTudo', valor: e.target.checked }, e.target.checked ? 'Liberar tudo ligado.' : 'Liberar tudo desligado.'));
$('btnPinFamilia').addEventListener('click', async () => {
  const pin = $('cfgPinFamilia').value;
  // Os recados dos dois PINs ficam no cartão de cada um (Sala 03/12, item 342: iam para o #statusConfig, na Tela inicial).
  if (!/^[0-9]{6,12}$/.test(pin)) { mostrar($('statusPinFamilia'), 'O PIN das crianças precisa ter de 6 a 12 números.'); return; }
  if (await gravarConfig({ campo: 'pinFamilia', valor: pin }, 'PIN das crianças gravado.', undefined, $('statusPinFamilia'))) $('cfgPinFamilia').value = '';
});
$('btnApagarPinFamilia').addEventListener('click', () => gravarConfig({ campo: 'pinFamilia', valor: '' }, 'PIN das crianças apagado: agora só o PIN do painel destrava.', undefined, $('statusPinFamilia')));
$('btnPinPainel').addEventListener('click', async () => {
  const pin = $('cfgPinNovo').value;
  if (!/^[0-9]{6,12}$/.test(pin)) { mostrar($('statusPinPainel'), 'O PIN precisa ter de 6 a 12 números.'); return; }
  if (pin !== $('cfgPinNovo2').value) { mostrar($('statusPinPainel'), 'Os dois PINs não bateram.'); return; }
  if (await gravarConfig({ campo: 'pinPainel', valor: pin }, 'PIN do painel trocado. Use o novo da próxima vez.', 'Confirme o PIN atual', $('statusPinPainel'))) {
    $('cfgPinNovo').value = ''; $('cfgPinNovo2').value = '';
  }
});

// ---------- Serviços de filmes e séries (PainelServicos.kt): os mesmos logins da tela da TV ----------

let timerServicos = null;
// Uma conta espera o código ser confirmado no celular: a página pergunta de novo a cada 3 s (e ao voltar para ela).
let servicosEsperando = false;
let servicosFalhou = false;
function agendarServicos() {
  clearTimeout(timerServicos);
  // Só com a aba à vista: a consulta renova a sessão do painel.
  if (servicosEsperando && (abaAberta('config') || !$('telaPrimeira').hidden) && document.visibilityState === 'visible') timerServicos = setTimeout(carregarServicos, 3000);
}
const SITUACAO_SERVICO = { desligado: 'desligado', entrando: 'entrando…', conectado: 'conectado', ilegivel: 'não consegui ler agora' };

/**
 * [soMudou]: a pergunta de 3 em 3 s troca só o serviço que mudou. Refazer tudo apagava a chave ou a senha que a pessoa
 * estava digitando em outro serviço e tirava o foco do teclado. Depois de uma ação daqui, refaz tudo.
 */
function desenharServicos(r, soMudou = false) {
  novoPedido('servicos');   // esta resposta é a mais nova: uma pergunta que ainda está no ar não desenha por cima
  servicosEsperando = false;
  clearTimeout(timerServicos);
  const caixa = $('cfgServicos');
  // O tempo que resta do código muda em toda resposta e não aparece na tela.
  const retrato = (s) => JSON.stringify([s, r.listas], (k, v) => (k === 'restaMs' ? undefined : v));
  const jaTem = new Map(soMudou ? [...caixa.children].map((b) => [b.dataset.servico, b]) : []);
  if (r.servicos.map((s) => s.id).join() !== [...jaTem.keys()].join()) { caixa.replaceChildren(); jaTem.clear(); }
  $('cfgServicosTmdb').textContent = r.servicos.some((s) => s.id === 'tmdb') ? r.atribuicaoTmdb : '';
  if (r.semChaves) { mostrar($('statusServicos'), 'Esta versão do Sofaly ainda não tem as chaves destes serviços. Eles aparecem depois da próxima atualização.'); return; }
  servicosEsperando = r.servicos.some((s) => s.situacao !== 'ilegivel' && !(s.situacao === 'conectado' && s.id !== 'tmdb') && s.sessao && s.sessao.estado === 'esperando');
  for (const s of r.servicos) {
    const antigo = jaTem.get(s.id);
    if (antigo && antigo.retrato === retrato(s)) continue;
    const bloco = document.createElement('div');
    bloco.className = 'linha-servico';
    bloco.dataset.servico = s.id;
    bloco.retrato = retrato(s);
    const topo = document.createElement('p');
    const nome = document.createElement('strong'); nome.textContent = s.nome;
    const est = document.createElement('span'); est.className = 'aviso-curto';
    est.textContent = s.id === 'tmdb' ? ' · ligado' : s.situacao === 'conectado' && s.usuario ? ` · conectado como ${s.usuario}` : ` · ${SITUACAO_SERVICO[s.situacao] || s.situacao}`;
    topo.append(nome, est);
    const frase = document.createElement('p'); frase.className = 'aviso-curto'; frase.textContent = s.frase;
    bloco.append(topo, frase);
    const botao = (rotulo, fazer, primario = true) => {
      const b = document.createElement('button'); b.type = 'button'; b.className = primario ? 'botao-secundario' : 'link'; b.textContent = rotulo;
      b.addEventListener('click', fazer); return b;
    };
    const agir = async (corpo, titulo, texto, rotulo, ok) => {
      mostrar($('statusServicos'), '');
      const resp = await confirmar(titulo, texto, rotulo, () => chamar('POST', '/api/servicos', corpo), false);
      if (resp) { desenharServicos(resp); if (ok) aviso(ok, 'ok'); }
    };
    const sessao = s.sessao;
    if (s.situacao === 'ilegivel') {
      // Há conta guardada que a TV não leu agora: nada de oferecer "Entrar" por cima.
    } else if (s.situacao === 'conectado' && s.id !== 'tmdb') {
      bloco.append(botao('Sair', () => agir({ acao: 'sair', servico: s.id }, `Sair do ${s.nome}?`,
        `A TV esquece a conta e para de falar com o ${s.nome}. O que está lá continua lá.`, 'Sair', `${s.nome}: saiu.`), false));
      if (s.sync) desenharSync(bloco, s, r, botao, agir);
    } else if (sessao && sessao.estado === 'esperando') {
      const passo = document.createElement('p');
      passo.className = 'aviso';
      const link = document.createElement('a');
      link.href = sessao.urlDireta; link.target = '_blank'; link.rel = 'noopener'; link.textContent = sessao.url.replace(/^https?:\/\//, '');
      passo.append('1. Toque em ', link, ` (abre o ${s.nome}). 2. Entre na sua conta e confirme o código:`);
      const cod = document.createElement('p'); cod.className = 'codigo-grande'; cod.textContent = sessao.codigo;
      const qr = document.createElement('img'); qr.alt = 'QR code do login'; qr.width = 180; qr.height = 180;
      qr.src = `/api/servicos/qr?servico=${s.id}&c=${encodeURIComponent(sessao.codigo)}`;
      const fim = document.createElement('p'); fim.className = 'aviso-curto'; fim.textContent = 'Esta página continua sozinha quando você terminar.';
      bloco.append(passo, cod, qr, fim, botao('Cancelar', async () => {
        try { desenharServicos(await chamar('POST', '/api/servicos', { acao: 'cancelar', servico: s.id })); } catch (e) { mostrar($('statusServicos'), textoErro(e)); }
      }, false));
    } else if (s.login === 'codigo') {
      if (sessao && sessao.estado === 'ok') aviso(`${s.nome} conectado${sessao.usuario ? ' como ' + sessao.usuario : ''}.`, 'ok');
      if (sessao && sessao.estado === 'erro') { const m = document.createElement('p'); m.className = 'aviso'; m.textContent = `Não deu certo: ${sessao.motivo}.`; bloco.append(m); }
      bloco.append(botao('Entrar', () => agir({ acao: 'entrar', servico: s.id }, `Entrar no ${s.nome}?`,
        `A TV pede um código ao ${s.nome}. Depois você abre o link, entra na sua conta e confirma o código.`, 'Pedir código')));
    } else if (s.login === 'chave') {
      const campo = document.createElement('input');
      campo.type = 'password'; campo.autocomplete = 'off'; campo.placeholder = 'Chave da API do MDBList'; campo.setAttribute('aria-label', 'Chave da API do MDBList');
      const ajuda = document.createElement('p'); ajuda.className = 'aviso-curto';
      const l = document.createElement('a'); l.href = 'https://mdblist.com/preferences/'; l.target = '_blank'; l.rel = 'noopener'; l.textContent = 'mdblist.com/preferences';
      ajuda.append('Opcional: suas listas do MDBList (como o Top 250) viram categorias em Filmes e Séries. 1. Abra ', l, ' e entre (ou crie uma conta grátis). 2. No fim da página, toque em API Access, gere a chave se ainda não tiver e copie. 3. Cole aqui e grave: a TV confere na hora.');
      // Opcional (a nota do Trakt já vem sem conta): 3 passos, sem digitar no controle da TV.
      const extra = document.createElement('div');
      bloco.append(extra);
      extra.append(ajuda, campo, botao('Gravar chave', () => {
        const chave = campo.value.trim();
        if (!/^[A-Za-z0-9]{16,64}$/.test(chave)) { mostrar($('statusServicos'), 'A chave do MDBList tem só letras e números.'); return; }
        agir({ acao: 'chave', servico: s.id, chave }, 'Gravar a chave do MDBList?', 'A TV confere a chave no MDBList antes de gravar.', 'Gravar', 'MDBList conectado.');   // deu certo: o bloco é refeito sem o campo; cancelou: a chave colada fica (#1662)
      }));
    } else if (s.login === 'senha') {
      const u = document.createElement('input'); u.autocomplete = 'username'; u.placeholder = 'Usuário do OpenSubtitles'; u.setAttribute('aria-label', 'Usuário do OpenSubtitles');
      const p = document.createElement('input'); p.type = 'password'; p.autocomplete = 'current-password'; p.placeholder = 'Senha'; p.setAttribute('aria-label', 'Senha do OpenSubtitles');
      bloco.append(u, p, botao('Entrar', () => {
        if (!u.value.trim() || !p.value) { mostrar($('statusServicos'), 'Digite o usuário e a senha do OpenSubtitles.'); return; }
        agir({ acao: 'senha', servico: s.id, usuario: u.value.trim(), senha: p.value }, 'Entrar no OpenSubtitles?',
          'A TV entra na sua conta para conferir e guarda tudo cifrado.', 'Entrar', 'OpenSubtitles conectado.');
      }));
    }
    if (antigo) antigo.replaceWith(bloco); else caixa.appendChild(bloco);
  }
  agendarServicos();
}

// Sincronização de uma conta conectada (a mesma tela SincronizarActivity da TV). Tudo começa desligado; LIGAR pede o PIN.
const OPCOES_SYNC = [
  ['interesses', 'Interesses', 'O que você marca aqui aparece lá e o de lá aparece aqui.'],
  ['assistidos', 'Já assistidos', 'Filmes e episódios vistos ficam marcados nos dois lados.'],
  ['continuar', 'Continuar de onde parou', 'Parou no celular? A TV continua do mesmo ponto, e o contrário.'],
  ['contar', 'Contar o que assisto', 'A TV avisa o serviço enquanto você assiste. Nunca no Modo visita nem no perfil infantil.'],
];

function desenharSync(bloco, s, r, botao, agir) {
  const y = s.sync;
  const caixa = document.createElement('div'); caixa.className = 'sync-servico';
  const parado = y.parado === 'bloqueado' ? 'Parado: Modo visita ou perfil infantil ativo.'
    : y.parado === 'outroPerfil' ? 'Parado: a sincronização é de outro perfil.' : y.aviso;
  if (parado) { const p = document.createElement('p'); p.className = 'aviso'; p.textContent = parado; caixa.append(p); }
  if (s.id !== 'mdblist') {
    const quando = document.createElement('p'); quando.className = 'aviso-curto';
    quando.textContent = y.ultima ? `Última sincronização: ${new Date(y.ultima).toLocaleString(localPainel())}.` : 'Ainda não sincronizou.';
    caixa.append(quando);
    for (const [campo, rotulo, explica] of OPCOES_SYNC) {
      const nomeOp = campo === 'interesses' && s.id === 'simkl' ? 'Interesses (Plan to Watch)' : rotulo;
      const linha = document.createElement('label'); linha.className = 'linha-check';
      const c = document.createElement('input'); c.type = 'checkbox'; c.checked = !!y.opcoes[campo];
      const t = document.createElement('span'); t.append(' ', nomeOp, '. ');   // o ponto fora do nome: o tradutor acha "Já assistidos"
      const d = document.createElement('span'); d.className = 'aviso-curto'; d.textContent = explica;
      linha.append(c, t, d);
      c.addEventListener('change', async () => {
        const valor = c.checked; c.checked = !valor;   // só muda de verdade quando a TV gravar
        const corpo = { acao: 'opcao', servico: s.id, campo, valor };
        if (valor) { await agir(corpo, `Ligar "${nomeOp}"?`, `A TV passa a trocar isso com o ${s.nome}.`, 'Ligar', `${nomeOp}: ligado.`); return; }
        try { desenharServicos(await chamar('POST', '/api/servicos', corpo)); } catch (e) { mostrar($('statusServicos'), textoErro(e)); }
      });
      caixa.append(linha);
    }
    caixa.append(botao('Sincronizar agora', async (ev) => {
      const b = ev.currentTarget; b.disabled = true; mostrar($('statusServicos'), 'Sincronizando…');
      try { desenharServicos(await chamar('POST', '/api/servicos', { acao: 'sincronizar', servico: s.id })); mostrar($('statusServicos'), 'Sincronizado.'); }
      catch (e) { b.disabled = false; mostrar($('statusServicos'), textoErro(e)); }
    }, false));
  }
  if (s.id !== 'simkl') {
    const resumo = document.createElement('p'); resumo.className = 'aviso-curto';
    resumo.textContent = r.listas.length ? `Listas no catálogo: ${r.listas.map((l) => l.n).join(', ')}.` : 'Nenhuma lista no catálogo.';
    const escolha = document.createElement('div');
    caixa.append(resumo, botao('Escolher listas', async (ev) => {
      const b = ev.currentTarget; b.disabled = true; mostrar($('statusServicos'), 'Buscando as suas listas…');
      try {
        const resp = await chamar('POST', '/api/servicos', { acao: 'listasDisponiveis', servico: s.id });
        mostrar($('statusServicos'), '');
        desenharEscolhaListas(escolha, resp, agir);
      } catch (e) { mostrar($('statusServicos'), textoErro(e)); }
      b.disabled = false;
    }, false), escolha);
  }
  if (s.id === 'trakt' || s.id === 'simkl') {
    const f = document.createElement('p'); f.className = 'aviso-curto';
    f.textContent = s.id === 'trakt' ? 'Dados de Trakt.tv.' : 'Dados de Simkl.com.';
    caixa.append(f);
  }
  bloco.append(caixa);
}

function desenharEscolhaListas(escolha, resp, agir) {
  escolha.replaceChildren();
  // As já escolhidas aparecem mesmo se a rede não trouxe, para poder desmarcar.
  const todas = [...resp.listas];
  for (const l of resp.disponiveis || []) if (!todas.some((x) => x.chave === l.chave)) todas.push(l);
  if (!todas.length) { const p = document.createElement('p'); p.className = 'aviso-curto'; p.textContent = 'Não achei listas nesta conta.'; escolha.append(p); return; }
  const marcadas = new Set(resp.listas.map((l) => l.chave));
  const dica = document.createElement('p'); dica.className = 'aviso-curto';
  dica.textContent = `Cada lista vira uma categoria em Filmes e Séries (até ${resp.maxListas}). Só aparecem os títulos que estão na sua lista de canais.`;
  escolha.append(dica);
  for (const l of todas) {
    const linha = document.createElement('label'); linha.className = 'linha-check';
    const c = document.createElement('input'); c.type = 'checkbox'; c.checked = marcadas.has(l.chave);
    c.addEventListener('change', () => {
      if (c.checked && marcadas.size >= resp.maxListas) { c.checked = false; mostrar($('statusServicos'), `No máximo ${resp.maxListas} listas.`); return; }
      if (c.checked) marcadas.add(l.chave); else marcadas.delete(l.chave);
    });
    const t = document.createElement('span');
    t.textContent = ` ${l.n} · ${l.s === 'trakt' ? 'Trakt' : 'MDBList'} · ${l.t} títulos${l.d ? ' · ' + l.d : ''}`;
    linha.append(c, t); escolha.append(linha);
  }
  const gravar = document.createElement('button'); gravar.type = 'button'; gravar.className = 'botao-secundario'; gravar.textContent = 'Gravar listas';
  gravar.addEventListener('click', () => agir({ acao: 'escolherListas', listas: todas.filter((l) => marcadas.has(l.chave)) },
    'Gravar as listas?', 'As listas marcadas aparecem como categorias em Filmes e Séries.', 'Gravar', 'Listas gravadas.'));
  escolha.append(gravar);
}

async function carregarServicos() {
  const atual = novoPedido('servicos');
  try {
    const r = await chamar('GET', '/api/servicos');
    if (!atual()) return;
    desenharServicos(r, true);
    if (servicosFalhou) { servicosFalhou = false; mostrar($('statusServicos'), ''); }   // a TV voltou a responder
  } catch (e) {
    if (!atual()) return;
    servicosFalhou = true;
    mostrar($('statusServicos'), textoErro(e));
    agendarServicos();   // uma resposta perdida no Wi-Fi não encerra a espera do código
  }
}

// ---------- saúde (PainelSaude.kt) ----------

// Datas e números no idioma da página (i18n.js troca o lang; em português fica pt-BR). Algarismos sempre 0-9
// (-u-nu-latn): os padrões de tradução (P nos i18n-*.js) reconhecem números com \d, que não casa com ٠١٢ do árabe.
// Antes era 'pt-BR' fixo: em inglês aparecia "02/12/2026" (dia/mês) e "1.234 MB" (caça 02/12/2026, ângulo idiomas).
function localPainel() { return (document.documentElement.lang || 'pt-BR') + '-u-nu-latn'; }
function mb(b) { if (!Number.isFinite(b)) return '—'; return `${Math.round(b / 1048576).toLocaleString(localPainel())} MB`; }
function gb(b) { return `${(b / 1073741824).toLocaleString(localPainel(), { maximumFractionDigits: 1 })} GB`; }
function duracao(ms) {
  const min = Math.floor(ms / 60000), h = Math.floor(min / 60), d = Math.floor(h / 24);
  return d ? `${d} d ${h % 24} h` : h ? `${h} h ${min % 60} min` : `${min} min`;
}

function desenharNumeros(s, caixa = $('numerosSaude')) {
  caixa.replaceChildren();
  const item = (rotulo, valor, ruim, largo) => {
    const d = document.createElement('div');
    d.className = 'numero' + (ruim ? ' ruim' : '') + (largo ? ' largo' : '');
    const v = document.createElement('strong'); v.textContent = valor;
    const r = document.createElement('span'); r.textContent = rotulo;
    d.append(v, r); caixa.appendChild(d);
  };
  // Até 1 GB em MB; acima, em GB ("1.812 MB" quebrava a linha no celular).
  const tam = (b) => (b >= 1073741824 ? gb(b) : mb(b));
  const n = (x) => Number.isFinite(x);   // campo ausente (TV antiga, leitura que falhou): pula a linha em vez de "NaN MB"
  if (n(s.ramLivre) && n(s.ramTotal)) item(`RAM livre de ${tam(s.ramTotal)}`, tam(s.ramLivre), s.poucaMemoria);   // o número grande é só o livre: cabe no celular
  if (s.swapTotal) item(`swap livre de ${mb(s.swapTotal)}`, mb(s.swapLivre), s.swapLivre < s.swapTotal * 0.1);
  if (s.discoTotal) item(`espaço livre de ${gb(s.discoTotal)}`, gb(s.discoLivre), s.discoLivre < s.discoTotal * 0.1);
  const maisQuente = (s.temperaturas || []).reduce((a, t) => (!a || t.celsius > a.celsius ? t : a), null);
  if (maisQuente) item('temperatura', `${maisQuente.celsius.toLocaleString(localPainel())} °C`, maisQuente.celsius >= 80);
  if (s.termico) item('estado térmico', s.termico, !['normal', 'desconhecido'].includes(s.termico));
  if (n(s.ligadaHa)) item('ligada há', duracao(s.ligadaHa), false);
  // Ideia 41: tendência do espaço livre (uma medida por dia).
  if (n(s.discoDiasAteEncher)) item('o armazenamento enche, nesse ritmo', s.discoDiasAteEncher < 14 ? `em ${s.discoDiasAteEncher} dias` : `em ~${Math.round(s.discoDiasAteEncher / 7)} semanas`, s.discoDiasAteEncher <= 21, true);
  else if (n(s.discoMedidas) && s.discoTotal) item('espaço livre, tendência', s.discoMedidas < 5 ? 'medindo…' : 'estável', false);
  if (!caixa.children.length) item('ainda medindo', '…', false);
}

/** Nome de cada passo da manutenção da noite (ManutencaoNoturna.kt) e do resultado, em português simples. */
const PASSOS_MANUTENCAO = { acesso: 'acesso (avançado e túnel)', permissoes: 'permissões', limpeza: 'limpeza', agendamentos: 'despertadores e agendamentos', espaco: 'espaço livre' };
const RESULTADOS_MANUTENCAO = { ok: 'ok', consertado: 'consertado', falhou: 'falhou', pulado: 'pulado' };

/** Cartão "Acesso remoto": shell próprio, túnel do Claude e a última manutenção (SaudeAcesso.kt). */
function desenharAcesso(a) {
  const caixa = $('numerosAcesso');
  caixa.replaceChildren();
  if (!a) { mostrar($('acaoAcesso'), 'Esta versão do Sofaly ainda não mostra o acesso remoto.'); return; }
  const item = (rotulo, valor, ruim) => {
    const d = document.createElement('div');
    d.className = 'numero' + (ruim ? ' ruim' : '');
    const v = document.createElement('strong'); v.textContent = valor;
    const r = document.createElement('span'); r.textContent = rotulo;
    d.append(v, r); caixa.appendChild(d);
  };
  const estado = (x) => (x.estado === 'ok' ? 'no ar'
    : x.estado === 'fora' ? `fora há ${duracao((x.foraHaMin || 0) * 60000)}`
      : x.estado === 'ainda_nao_medido' ? 'sem leitura ainda' : 'desligado');
  item('acesso avançado do Sofaly', estado(a.shell), a.shell.estado === 'fora');
  item('túnel do Claude', a.tunel.faltaLogin ? 'falta entrar no Tailscale' : estado(a.tunel),
    a.tunel.estado === 'fora' || !!a.tunel.faltaLogin);
  const m = a.manutencao || {};
  const falhas = (m.passos || []).filter((p) => p.resultado === 'falhou').length;
  item('manutenção da noite', m.em ? `${new Date(m.em).toLocaleString(localPainel(), { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' })}`
    + (falhas ? ` · ${falhas} falha(s)` : ' · ok') : 'ainda não rodou', falhas > 0);
  // O que fazer (texto da própria TV) e o erro do túnel, se houver.
  mostrar($('acaoAcesso'), [a.acao, a.tunel.erro ? `Túnel: ${a.tunel.erro}` : ''].filter(Boolean).join(' '));
  const lista = $('listaManutencao');
  lista.replaceChildren();
  for (const p of m.passos || []) {
    const linha = document.createElement('div');
    linha.className = 'linha-registro';
    const q = document.createElement('span'); q.className = 'quando';
    q.textContent = RESULTADOS_MANUTENCAO[p.resultado] || p.resultado;
    linha.append(q, ' ', PASSOS_MANUTENCAO[p.nome] || p.nome, p.detalhe ? ` · ${p.detalhe}` : '');
    lista.appendChild(linha);
  }
}

// ---------- erros do launcher -> relato particular para a Sofaly (11/11/2026; item 6 do Brainstorm 26/11/2026) ----------
// Antes abria uma issue no repositório público do GitHub. Agora a TV manda o relato assinado para o api.sofaly.tv
// (PainelExtras "erros/relatar"), que guarda em particular; a Sofy transforma em issue só o que é técnico.
// O que já foi mandado (contagem dos erros no momento do envio): voltar à aba Saúde não reabilita o mesmo relato,
// que gastaria a cota de 5 por dia (revisor 26/11). Erro novo muda a contagem e libera o botão.
let relatoEnviado = null;
let relatoAtual = null;
$('btnRelatarErros').addEventListener('click', async () => {
  const b = $('btnRelatarErros');
  b.disabled = true;
  mostrar($('statusRelatar'), 'Enviando…');
  try { await chamar('POST', '/api/extras/erros/relatar', {}); relatoEnviado = relatoAtual; mostrar($('statusRelatar'), 'Enviado. Obrigado!'); }
  catch (e) { mostrar($('statusRelatar'), textoErro(e)); b.disabled = false; }
});

async function carregarErros() {
  const resumo = $('resumoErros');
  const botao = $('btnRelatarErros');
  try {
    const r = await chamar('GET', '/api/extras/erros');
    const n = (r.erros || []).length;
    if (n === 0) { resumo.textContent = 'Nenhum erro guardado.'; botao.hidden = true; return; }
    resumo.textContent = r.erros_nesta_versao > 0
      ? `${r.erros_nesta_versao} erro(s) nesta versão, ${r.total_guardados} guardados no total.`
      : `Nenhum erro nesta versão. ${r.total_guardados} guardado(s) de versões anteriores.`;
    relatoAtual = `${r.erros_nesta_versao}/${r.total_guardados}`;
    const jaFoi = relatoAtual === relatoEnviado;
    botao.hidden = false; botao.disabled = jaFoi;
    if (!jaFoi) mostrar($('statusRelatar'), '');
  } catch (e) { resumo.textContent = textoErro(e); botao.hidden = true; }
}

// ---------- Observador (ObserverTv.kt, fase 1: só observa e anota) ----------

/** Nome de cada achado do juiz (ObserverCore.Kind), em português simples. */
const ACHADOS_OBSERVADOR = { NO_INTERNET: 'sem internet', SLOW_INTERNET: 'internet lenta', WEAK_WIFI: 'Wi-Fi fraco',
  LOW_MEMORY: 'pouca memória', MEMORY_PRESSURE: 'memória apertada', SLOW_HOME: 'tela inicial lenta', LOW_DISK: 'pouco espaço',
  // Fase 2: dentro dos limites, mas fora do normal desta casa nesta hora (ObserverBaseline).
  UNUSUAL_LATENCY: 'internet diferente do normal', UNUSUAL_MEMORY: 'memória diferente do normal',
  UNUSUAL_WIFI: 'Wi-Fi diferente do normal', UNUSUAL_FRAMES: 'tela inicial diferente do normal' };

/** Cartão "Observador": as últimas leituras, o que está fora do normal agora e o registro (mais novo primeiro). */
async function carregarObservador() {
  const caixa = $('numerosObservador'), agora = $('agoraObservador'), lista = $('listaObservador');
  let o;
  try { o = await chamar('GET', '/api/observer'); } catch (e) {
    caixa.replaceChildren(); lista.replaceChildren();
    agora.textContent = e && e.status === 404 ? 'Esta versão do Sofaly ainda não tem o Observador.' : textoErro(e);
    return;
  }
  const atuais = new Set((o.now || []).map((f) => f.kind));
  desenharSofy(o.now);
  caixa.replaceChildren();
  const item = (rotulo, valor, ruim) => {
    const d = document.createElement('div');
    d.className = 'numero' + (ruim ? ' ruim' : '');
    const v = document.createElement('strong'); v.textContent = valor;
    const r = document.createElement('span'); r.textContent = rotulo;
    d.append(v, r); caixa.appendChild(d);
  };
  const s = o.signals || {};
  const num = (x) => x.value.toLocaleString(localPainel());
  if (s.MEMORY_AVAILABLE_MB) item('memória livre', `${num(s.MEMORY_AVAILABLE_MB)} MB`, atuais.has('LOW_MEMORY'));
  if (s.LATENCY_MS) item('latência', `${num(s.LATENCY_MS)} ms`, atuais.has('SLOW_INTERNET'));
  if (s.WIFI_DBM && s.WIFI_DBM.value > -127 && s.WIFI_DBM.value < 0) item('sinal do Wi-Fi', `${s.WIFI_DBM.value} dBm`, atuais.has('WEAK_WIFI'));
  if (s.SLOW_FRAMES_PCT) item('quadros lentos', `${num(s.SLOW_FRAMES_PCT)}%`, atuais.has('SLOW_HOME'));
  if (s.DISK_FREE_MB) item('espaço livre', s.DISK_FREE_MB.value >= 1024 ? gb(s.DISK_FREE_MB.value * 1048576) : `${num(s.DISK_FREE_MB)} MB`, atuais.has('LOW_DISK'));
  if (!caixa.children.length) item('ainda medindo', '…', false);
  // Cada parte num nó próprio: o rótulo e o porquê ("latência de 450 ms (limite 400)") são traduzidos um a um (i18n P).
  agora.replaceChildren();
  if (!(o.now || []).length) agora.textContent = 'Tudo normal agora.';
  (o.now || []).forEach((f, i) => {
    if (i) agora.append(' · ');
    const nome = document.createElement('strong'); nome.textContent = ACHADOS_OBSERVADOR[f.kind] || f.kind;
    const porque = document.createElement('span'); porque.textContent = f.why;
    agora.append(nome, ' ', porque);
  });
  lista.replaceChildren();
  for (const l of o.log || []) {
    const linha = document.createElement('div');
    linha.className = 'linha-registro';
    const q = document.createElement('span'); q.className = 'quando';
    q.textContent = new Date(l.at).toLocaleString(localPainel(), { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' });
    const nome = document.createElement('strong');
    nome.textContent = EVENTOS_OBSERVADOR[l.event] || ACHADOS_OBSERVADOR[l.kind] || l.kind;
    const porque = document.createElement('span'); porque.textContent = l.why;   // na sonda: a hora aprendida ("3h")
    linha.append(q, ' ', nome, ' ', porque);
    lista.appendChild(linha);
  }
  if (!lista.children.length) lista.appendChild(Object.assign(document.createElement('p'), { className: 'aviso-curto', textContent: 'Nada fora do normal nos últimos 7 dias.' }));
}

/** A Sofy no cartão do Observador: cara do estado de agora (toca o movimento quando a cara muda) e a chave da voz. */
async function desenharSofy(agora) {
  const lugar = $('sofyObservador'), chave = $('sofyFala');
  if (!lugar || typeof Sofy === 'undefined') return;
  let d;
  try { d = await Sofy.carregar(); } catch (e) { lugar.closest('.sofy-linha').hidden = true; return; }   // versão sem a Sofy
  const expr = Sofy.expressaoDoObservador(agora);
  let svg = lugar.querySelector('svg');
  if (!svg) { svg = Sofy.criar(expr, { tamanho: 84 }); svg.setAttribute('aria-hidden', 'true'); lugar.appendChild(svg); Sofy.tocar(svg, expr); }
  else if (svg._sofy.expr !== expr) Sofy.tocar(svg, expr);
  chave.checked = !!d.voice_on;
  // Ideia 41: "Ajudar outras casas" (fichas comunitárias), desligado de fábrica.
  const ajudar = $('sofyAjudarCasas');
  if (ajudar) {
    // 2º consentimento (#541): o relato dos consertos tem a sua própria caixinha e só liga depois de mostrar o que vai.
    const consertos = $('sofyAjudarConsertos');
    const falhas = $('sofyRelatoriosFalhas');
    const mostrar = (r) => {
      novoPedido('sofyOpcoes');   // uma leitura velha que ainda está no ar não volta por cima desta
      ajudar.checked = !!r.community_share; consertos.checked = !!r.fleet_consent; consertos.disabled = !r.community_share;
      // Relatórios de falhas: independente de "Ajudar outras casas" (como na TV); some se o build não tem o serviço.
      if ('sentry_on' in r) { $('blocoSentry').hidden = !r.sentry_available; falhas.checked = !!r.sentry_on; }
    };
    const vale = novoPedido('sofyOpcoes');
    try { const r = await chamar('GET', '/api/sofy'); if (vale()) mostrar(r); } catch (e) { /* fica como está */ }
    if (!ajudar.dataset.ligada) {
      ajudar.dataset.ligada = '1';
      ajudar.addEventListener('change', async () => {
        try { mostrar(await chamar('POST', '/api/sofy', { community_share: ajudar.checked })); }
        catch (e) { ajudar.checked = !ajudar.checked; }
      });
      falhas.addEventListener('change', async () => {
        const ligar = falhas.checked;
        try {
          const r = ligar
            ? await confirmar('Enviar relatórios de falhas', falhas.closest('div').querySelector('.aviso-curto').textContent,
              'Enviar relatórios de falhas', () => chamar('POST', '/api/sofy', { sentry_report: true }), false)
            : await chamar('POST', '/api/sofy', { sentry_report: false });
          if (r) mostrar(r); else falhas.checked = false;   // fechou o quadro sem confirmar: nada mudou
        } catch (e) { falhas.checked = !ligar; }
      });
      consertos.addEventListener('change', async () => {
        const ligar = consertos.checked;
        try {
          const r = ligar
            ? await confirmar('Contar também como foram os consertos?',
              'Uma vez por dia, sem dizer de qual casa: o modelo da TV, o que quebrou e o que consertou. O que nunca sai está em "Como funciona", nesta mesma página.',
              'Sim, contar', () => chamar('POST', '/api/sofy', { fleet_consent: true }), false)
            : await chamar('POST', '/api/sofy', { fleet_consent: false });
          if (r) mostrar(r); else consertos.checked = false;   // fechou o quadro sem confirmar: nada mudou
        } catch (e) { consertos.checked = !ligar; }
      });
    }
  }
  sofyIa();
  if (!chave.dataset.ligada) {
    chave.dataset.ligada = '1';
    chave.addEventListener('change', async () => {
      try { const r = await chamar('POST', '/api/sofy', { voice: chave.checked }); d.voice_on = r.voice_on; Sofy.tocar(svg, chave.checked ? 'HAPPY' : 'SLEEPING'); }
      catch (e) { chave.checked = !chave.checked; }
    });
  }
}

// ---------- "Ajudar outras casas": como funciona e o que vai hoje (PanelHelpHomes.kt) ----------
// As listas são as mesmas da tela da TV (hoh_goes_list / hoh_never_list), traduzidas pelo dicionário do painel.
const AJUDA_VAI = ['O modelo da TV e a versão da Sofaly', 'O que quebrou, em categorias', 'Nome e versão dos apps que travaram ou ficaram lentos',
  'O que consertou e se deu certo', 'Memória e rede em faixas (boa ou fraca)'];
const AJUDA_NUNCA = ['Seu nome e o nome da sua rede', 'O que você assiste e quando', 'A lista dos seus apps e o que você digita',
  'Fotos, voz e endereço (o IP não fica guardado)'];

function desenharAjudaCasas(r) {
  const lista = (el, itens) => el.replaceChildren(...itens.map((t) => Object.assign(document.createElement('li'), { textContent: t })));
  lista($('ajudaVai'), AJUDA_VAI);
  lista($('ajudaNunca'), AJUDA_NUNCA);
  $('ajudaEstado').textContent = r.fleet_consent ? 'Ligado: uma vez por dia esta TV conta como foram os consertos'
    : r.community_share ? 'Ligado pelo painel: só os apps que travaram ou ficaram lentos e as regras de conferir telas'
    : 'Desligado: nada desta TV é compartilhado';
  const naoVai = 'Não vai: desligado nesta TV';
  const pacote = {};
  pacote[r.url_cases] = r.today_cases || naoVai;
  pacote[r.url_lessons] = r.today_lessons || naoVai;
  // Relatórios de falhas (Sentry): o envelope de hoje e, fora do pacote, qual trava segurou o envio (como na tela da TV).
  if (r.sentry_available && r.url_sentry) pacote[r.url_sentry] = r.today_sentry || naoVai;
  if (r.sentry_state) pacote['sentry_state (not sent)'] = r.sentry_state;
  $('ajudaPacote').textContent = JSON.stringify(pacote, null, 2);
}

async function carregarAjudaCasas() {
  try { desenharAjudaCasas(await chamar('GET', '/api/help-homes')); }
  catch (e) { mostrar($('statusAjuda'), textoErro(e)); }
}

$('detAjudaCasas').addEventListener('toggle', () => { if ($('detAjudaCasas').open) carregarAjudaCasas(); });
$('btnEsquecerAjuda').addEventListener('click', async () => {
  const r = await confirmar('Esquecer o que já mandei', 'Troca o código desta TV. O que já foi não tem mais como ser ligado a ela e some em até 30 dias.',
    'Esquecer o que já mandei', () => chamar('POST', '/api/help-homes/forget'));
  if (r) { desenharAjudaCasas(r); mostrar($('statusAjuda'), 'Pronto. Código novo daqui em diante; o que já foi some em até 30 dias.'); }
});

/** Linhas do registro que não são achados: a sonda da madrugada e a prova de congelamento (fase 3). */
const EVENTOS_OBSERVADOR = {
  night: 'sonda da madrugada',
  trial_start: 'congelado, em prova',
  trial_kept: 'congelado e conferido',
  trial_undone: 'congelamento desfeito',
};

async function carregarSaude() {
  carregarErros();   // em paralelo: não espera a lista de memória
  carregarObservador();   // em paralelo também: lê só memória e prefs da TV
  const status = $('statusSaude');
  const lista = $('listaMemoria');
  const atual = novoPedido('saude');
  mostrar(status, '');
  try {
    const rapido = await chamar('GET', '/api/saude?rapido=1');   // os números na hora; a lista leva uns segundos
    if (!atual()) return;
    desenharNumeros(rapido);
    desenharAcesso(rapido.acesso);
    // A última lista lida aparece na hora (a nova leva ~4 s com a TV dormindo) e é trocada quando chega.
    if (rapido.apps && rapido.apps.length) desenharPesados(lista, rapido.apps);
    else lista.replaceChildren(Object.assign(document.createElement('p'), { className: 'aviso', textContent: 'Lendo…' }));
    const s = await chamar('GET', '/api/saude');
    if (!atual()) return;
    desenharNumeros(s);
    if (s.semShell) { lista.replaceChildren(); mostrar(status, 'O acesso avançado do Sofaly não respondeu: sem a lista de memória e sem liberar (a depuração sem fio está ligada?).'); return; }
    desenharPesados(lista, s.apps || []);
  } catch (e) {
    if (!atual()) return;
    if (!lista.querySelector('.linha-registro')) lista.replaceChildren();   // tira o "Lendo…"
    mostrar(status, textoErro(e));
  }
}

/** Quem mais segura memória (lista da aba Saúde): a guardada no ?rapido=1 e a nova usam o mesmo desenho. */
function desenharPesados(lista, apps) {
  lista.replaceChildren();
  for (const a of apps) {
    const linha = document.createElement('div');
    linha.className = 'linha-registro';
    const q = document.createElement('span'); q.className = 'quando'; q.textContent = mb(a.kb * 1024);
    linha.append(q, ' ', a.nome);
    // Quem está pesando (estudo do Tellyscope, 22/11/2026): processador no último minuto e internet de hoje.
    if (a.cpu >= 1 || a.rede > 0) {
      const x = document.createElement('span'); x.className = 'aviso-curto';
      x.textContent = [a.cpu >= 1 ? ` · CPU ${Math.round(a.cpu)}%` : '', a.rede > 0 ? ` · ↓↑ ${mb(a.rede)}` : ''].join('');
      linha.appendChild(x);
    }
    if (a.nome !== a.processo) { const p = document.createElement('span'); p.className = 'aviso-curto'; p.textContent = ` ${a.processo}`; linha.appendChild(p); }
    lista.appendChild(linha);
  }
}

$('btnLiberar').addEventListener('click', async () => {
  const b = $('btnLiberar');
  b.disabled = true;
  mostrar($('statusSaude'), 'Liberando…');
  try {
    const r = await chamar('POST', '/api/saude/liberar');
    mostrar($('statusSaude'), r.ganho > 0 ? `Pronto: ${mb(r.ganho)} a mais de RAM livre.` : 'Pronto. Não havia muito o que fechar.');
    await carregarSaude().catch(() => {});
    if (r.ganho > 0) mostrar($('statusSaude'), `Pronto: ${mb(r.ganho)} a mais de RAM livre.`);
  } catch (e) { mostrar($('statusSaude'), textoErro(e)); }
  b.disabled = false;
});

// ---------- fotos do protetor (FotosProtetor.kt) ----------

/** Nome que a TV aceita: troca o que não for letra/número/espaço/.-_ por "_" e garante a extensão. */
function nomeDeFoto(nome) {
  const ext = (/\.(jpe?g|png|webp)$/i.exec(nome) || ['.jpg'])[0].toLowerCase();
  let base = nome.replace(/\.[^.]*$/, '').replace(/[^\p{L}\p{N} ._-]/gu, '_').replace(/^\.+/, '').slice(0, 90);
  if (base.length < 1) base = 'foto';
  return base + ext;
}

/**
 * A home que vai escurecendo (o modo padrão da TV) não mostra as fotos e vídeos do protetor: só o descanso de tela.
 * O servidor diz o modo (homeEscurece) e os dois cartões avisam como trocar (caça r25).
 */
function avisarModoEscurece(r) {
  document.querySelectorAll('[data-modo-escurece]').forEach((p) => { p.hidden = !r.homeEscurece; });
}

async function carregarFotos() {
  const grade = $('gradeFotos');
  const atual = novoPedido('fotos');   // duas cargas cruzadas (enviar + apagar) não dobram a grade (item 379)
  let r;
  try { r = await chamar('GET', '/api/fotos'); } catch (e) { if (atual()) { grade.replaceChildren(); mostrar($('statusFotos'), textoErro(e)); } return; }
  if (!atual()) return;
  grade.replaceChildren();
  if (faltaLista(r, 'fotos')) { mostrar($('statusFotos'), textoErro(RESPOSTA_INCOMPLETA())); return; }
  avisarModoEscurece(r);
  if (!r.fotos.length) { mostrar($('statusFotos'), 'Nenhuma foto ainda.'); return; }
  mostrar($('statusFotos'), `${r.fotos.length} foto(s) na TV.`);
  for (const f of r.fotos) {
    const caixa = document.createElement('figure');
    caixa.className = 'foto';
    const img = document.createElement('img');
    img.loading = 'lazy'; img.alt = f.nome;
    img.src = `/api/fotos/ver?nome=${encodeURIComponent(f.nome)}`;
    const legenda = document.createElement('figcaption');
    const apagar = document.createElement('button');
    apagar.type = 'button'; apagar.className = 'link'; apagar.textContent = 'apagar';
    apagar.addEventListener('click', async () => {
      try { await chamar('POST', `/api/fotos/apagar?nome=${encodeURIComponent(f.nome)}`); carregarFotos(); }
      catch (e) { mostrar($('statusFotos'), textoErro(e)); }
    });
    const nomeFoto = document.createElement('span');
    nomeFoto.id = 'foto-' + r.fotos.indexOf(f); nomeFoto.textContent = f.nome;
    const transmitirFoto = botaoTransmitir('foto', f.nome, $('statusFotos'));
    // Leitor de tela: "apagar" e "transmitir" de qual foto (aria-labelledby = o rótulo do botão + o nome da foto).
    for (const b of [transmitirFoto, apagar]) { b.id = nomeFoto.id + '-' + (b === apagar ? 'a' : 't'); b.setAttribute('aria-labelledby', b.id + ' ' + nomeFoto.id); }
    legenda.append(nomeFoto, ' · ', transmitirFoto, ' · ', apagar);
    caixa.append(img, legenda);
    grade.appendChild(caixa);
  }
}

$('arquivoFotos').addEventListener('change', async (ev) => {
  const arquivos = [...ev.target.files];
  ev.target.value = '';
  let ok = 0;
  for (const [i, a] of arquivos.entries()) {
    try {
      await enviarComProgresso(`/api/fotos/enviar?nome=${encodeURIComponent(nomeDeFoto(a.name))}`, a, (p) =>
        mostrar($('statusFotos'), `Enviando ${i + 1} de ${arquivos.length}… ${Math.round(p * 100)}%`));
      ok++;
    } catch (e) { mostrar($('statusFotos'), `${a.name}: ${textoErro(e)}`); await new Promise((r) => setTimeout(r, 1500)); }
  }
  await carregarFotos();
  if (arquivos.length) mostrar($('statusFotos'), `${ok} de ${arquivos.length} foto(s) enviada(s).`);
});

// ---------- transmitir foto/vídeo para outra TV (PanelCast.kt, 03/12/2026) ----------

/**
 * Depois de mandar, a TV conta como foi (GET /api/cast/estado): o envio é assíncrono e antes o painel ficava em "Enviando…"
 * para sempre, até quando falhava. Pergunta a cada 2 s por até 40 s e mostra o motivo; o texto de cada situação é fixo (sem o
 * nome da TV) para o painel traduzir. "falhou" é também o que um painel antigo recebe: mostra o texto genérico.
 */
const TEXTO_CAST = {
  tocando: 'Tocando na outra TV.',
  acabou: 'A transmissão acabou.',
  falhou: 'Não consegui enviar. A outra TV está ligada e na mesma rede?',
  nao_tocou: 'A outra TV não conseguiu tocar isto. Tente de novo ou escolha outra coisa.',
  perdeu: 'A conexão com a outra TV caiu.',
  sem_rede: 'Esta TV não está na rede da casa, então não consegue enviar.',
  identidade: 'A outra TV mudou de identidade. Aprove primeiro na própria TV.',
};
async function acompanharEnvio(status) {
  const atual = novoPedido('castEstado');   // um envio novo cancela o acompanhamento do anterior
  let falha = null;
  for (let i = 0; i < 20; i++) {
    await new Promise(ok => setTimeout(ok, 2000));
    if (!atual()) return;
    let r;
    try { r = await chamar('GET', '/api/cast/estado'); falha = null; } catch (e) { falha = e; continue; }
    if (!atual()) return;
    const t = TEXTO_CAST[r.situacao];
    if (t) { mostrar(status, t); if (r.situacao !== 'tocando' || i >= 3) return; }
  }
  if (falha) mostrar(status, textoErro(falha));   // a TV sumiu no meio: não fica "Enviando…" para sempre
}

/** Procura as TVs com Chromecast, mostra uma lista ao lado do item e manda o arquivo. [de] = "foto" ou "video". */
async function transmitirPara(de, nome, ancora, status) {
  const antiga = ancora.parentElement.querySelector('.cast-escolha');
  if (antiga) { antiga.remove(); return; }
  const atual = novoPedido('castItem');   // a procura leva uns segundos: um segundo toque não põe duas listas
  mostrar(status, 'Procurando TVs…');
  let r;
  try { r = await chamar('GET', '/api/cast/aparelhos'); } catch (e) { if (atual()) mostrar(status, textoErro(e)); return; }
  if (!atual()) return;
  // Resposta sem a lista ({}: outra versão da TV) mostra o aviso padrão, não "nenhuma TV".
  if (!Array.isArray((r || {}).aparelhos)) { mostrar(status, MSG_RESPOSTA_INESPERADA); return; }
  if (!r.aparelhos.length) { mostrar(status, 'Nenhuma TV encontrada.'); return; }
  const lista = document.createElement('span');
  lista.className = 'cast-escolha';
  for (const a of r.aparelhos) {
    const b = document.createElement('button');
    b.type = 'button'; b.className = 'link'; b.textContent = a.nome;
    b.addEventListener('click', async () => {
      lista.remove();
      try {
        await chamar('POST', `/api/cast/enviar?de=${de}&nome=${encodeURIComponent(nome)}&aparelho=${encodeURIComponent(a.id)}`);
        mostrar(status, `Enviando para ${a.nome}…`);
        acompanharEnvio(status);
      } catch (e) { mostrar(status, textoErro(e)); }
    });
    lista.append(' ', b);
  }
  const parar = document.createElement('button');
  parar.type = 'button'; parar.className = 'link'; parar.textContent = 'parar transmissão';
  parar.addEventListener('click', async () => {
    lista.remove();
    try { await chamar('POST', '/api/cast/parar'); mostrar(status, 'Transmissão parada.'); } catch (e) { mostrar(status, textoErro(e)); }
  });
  lista.append(' · ', parar);
  ancora.after(lista);
  mostrar(status, 'Escolha a TV.');
}

function botaoTransmitir(de, nome, status) {
  const b = document.createElement('button');
  b.type = 'button'; b.className = 'link'; b.textContent = 'transmitir';
  b.addEventListener('click', () => transmitirPara(de, nome, b, status));
  return b;
}

/** "Transmitir para outra TV" do que toca agora (canal ao vivo ou rádio; o player é quem envia, ver CastAgora.kt). */
$('btnCastAgora').addEventListener('click', async () => {
  const status = $('statusCast'), lista = $('listaCast');
  const atual = novoPedido('cast');   // dois toques seguidos não dobram as TVs (item 379)
  lista.replaceChildren();
  mostrar(status, 'Procurando TVs…');
  let r;
  try { r = await chamar('GET', '/api/cast/aparelhos'); } catch (e) { if (atual()) mostrar(status, textoErro(e)); return; }
  if (!atual()) return;
  lista.replaceChildren();
  // Resposta sem a lista ({}: outra versão da TV) mostra o aviso padrão, não "nenhuma TV".
  if (!Array.isArray((r || {}).aparelhos)) { mostrar(status, MSG_RESPOSTA_INESPERADA); return; }
  if (!r.aparelhos.length) { mostrar(status, 'Nenhuma TV encontrada.'); return; }
  for (const a of r.aparelhos) {
    const b = document.createElement('button');
    b.type = 'button'; b.className = 'link'; b.textContent = a.nome;
    b.addEventListener('click', async () => {
      lista.replaceChildren();
      try {
        await chamar('POST', `/api/cast/enviar?de=agora&aparelho=${encodeURIComponent(a.id)}`);
        mostrar(status, `Enviando para ${a.nome}…`);
        acompanharEnvio(status);
      } catch (e) { mostrar(status, textoErro(e)); }
    });
    lista.append(' ', b);
  }
  const parar = document.createElement('button');
  parar.type = 'button'; parar.className = 'link'; parar.textContent = 'parar transmissão';
  parar.addEventListener('click', async () => {
    lista.replaceChildren();
    try { await chamar('POST', '/api/cast/parar'); mostrar(status, 'Transmissão parada.'); } catch (e) { mostrar(status, textoErro(e)); }
  });
  lista.append(' · ', parar);
  mostrar(status, 'Escolha a TV.');
});

// ---------- vídeos do protetor (VideosProtetor.kt) ----------

/** Nome que a TV aceita: troca o que não for letra/número/espaço/.-_ por "_" e garante a extensão de vídeo. */
function nomeDeVideo(nome) {
  const ext = (/\.(mp4|m4v|mov|webm|mkv)$/i.exec(nome) || ['.mp4'])[0].toLowerCase();
  let base = nome.replace(/\.[^.]*$/, '').replace(/[^\p{L}\p{N} ._-]/gu, '_').replace(/^\.+/, '').slice(0, 90);
  if (base.length < 1) base = 'video';
  return base + ext;
}

async function carregarVideos() {
  const lista = $('listaVideos');
  const atual = novoPedido('videos');   // item 379: limpar só com a resposta na mão, e só a da última carga
  let r;
  try { r = await chamar('GET', '/api/videos'); } catch (e) { if (atual()) { lista.replaceChildren(); mostrar($('statusVideos'), textoErro(e)); } return; }
  if (!atual()) return;
  lista.replaceChildren();
  if (faltaLista(r, 'videos')) { mostrar($('statusVideos'), textoErro(RESPOSTA_INCOMPLETA())); return; }
  avisarModoEscurece(r);
  if (!r.videos.length) { mostrar($('statusVideos'), 'Nenhum vídeo ainda.'); return; }
  mostrar($('statusVideos'), `${r.videos.length} vídeo(s) na TV.`);
  for (const v of r.videos) {
    const linha = document.createElement('p');
    linha.className = 'aviso';
    const apagar = document.createElement('button');
    apagar.type = 'button'; apagar.className = 'link'; apagar.textContent = 'apagar';
    apagar.addEventListener('click', async () => {
      try { await chamar('POST', `/api/videos/apagar?nome=${encodeURIComponent(v.nome)}`); carregarVideos(); }
      catch (e) { mostrar($('statusVideos'), textoErro(e)); }
    });
    const nomeVideo = document.createElement('span');
    nomeVideo.id = 'video-' + r.videos.indexOf(v); nomeVideo.textContent = v.nome;
    const transmitirVideo = botaoTransmitir('video', v.nome, $('statusVideos'));
    for (const b of [transmitirVideo, apagar]) { b.id = nomeVideo.id + '-' + (b === apagar ? 'a' : 't'); b.setAttribute('aria-labelledby', b.id + ' ' + nomeVideo.id); }
    linha.append(nomeVideo, ' · ', tamanhoLegivel(v.tamanho), ' · ', transmitirVideo, ' · ', apagar);
    lista.appendChild(linha);
  }
}

$('arquivoVideos').addEventListener('change', async (ev) => {
  const arquivos = [...ev.target.files];
  ev.target.value = '';
  let ok = 0;
  for (const [i, a] of arquivos.entries()) {
    try {
      await enviarComProgresso(`/api/videos/enviar?nome=${encodeURIComponent(nomeDeVideo(a.name))}`, a, (p) =>
        mostrar($('statusVideos'), `Enviando ${i + 1} de ${arquivos.length}… ${Math.round(p * 100)}%`));
      ok++;
    } catch (e) { mostrar($('statusVideos'), `${a.name}: ${textoErro(e)}`); await new Promise((r) => setTimeout(r, 1500)); }
  }
  await carregarVideos();
  if (arquivos.length) mostrar($('statusVideos'), `${ok} de ${arquivos.length} vídeo(s) enviado(s).`);
});

// ---------- perfis e foto do perfil (FotoPerfil.kt; perfis sem conta Google desde 01/12/2026) ----------

async function carregarPerfis() {
  const lista = $('listaPerfis');
  let r;
  const vale = novoPedido('perfis');
  try { r = await chamar('GET', '/api/perfil'); } catch (e) { if (vale()) mostrar($('statusPerfil'), textoErro(e)); return; }
  if (!vale()) return;
  lista.replaceChildren();
  if (faltaLista(r, 'contas')) { mostrar($('statusPerfil'), textoErro(RESPOSTA_INCOMPLETA())); return; }
  $('dicaPerfilGoogle').hidden = !r.google;
  // Adicionar pessoa: some em modo visita e quando a TV já tem o máximo de perfis (LocalProfiles.canCreate).
  $('formPerfilLocal').hidden = !r.podeCriar;
  if (!r.contas.length) { mostrar($('statusPerfil'), 'A TV está sem conta Google (ou o Sofaly está sem a permissão de ver as contas).'); return; }
  for (const c of r.contas) {
    const q = `conta=${encodeURIComponent(c.conta)}`;
    const linha = document.createElement('div');
    linha.className = 'perfil-linha';
    let rosto;
    if (c.foto) {
      rosto = document.createElement('img');
      rosto.alt = '';
      rosto.src = `/api/perfil/foto?${q}&v=${c.foto}`;   // "v" muda quando a foto muda: o navegador não mostra a antiga
    } else {
      rosto = document.createElement('span');
      rosto.className = 'sem-foto';
      // Perfil local: a inicial do nome (o id "p-ana-x7k2" daria sempre "P"), como a bolinha da TV.
      // "mostrar" = o nome que a TV mostra ("Pessoa" num local sem nome guardado), nunca vazio.
      rosto.textContent = ((c.local && (c.nome || c.mostrar)) || c.conta).charAt(0).toUpperCase();
    }
    const nome = document.createElement('span');
    nome.className = 'nome';
    const estadoFoto = c.foto ? (c.manual ? ' · foto enviada por você' : ' · foto da conta Google') : ' · sem foto';
    // Perfil local: nada de id na tela; dois pedaços de texto, cada um com a sua tradução.
    if (c.local) nome.append(document.createTextNode('Perfil sem conta Google'), document.createTextNode(estadoFoto));
    else nome.textContent = c.conta + estadoFoto;
    // Nome que a TV mostra no lugar do usuário do e-mail (Perfil.nome).
    const apelido = document.createElement('input');
    apelido.type = 'text'; apelido.maxLength = 30; apelido.value = c.nome || '';
    apelido.placeholder = c.local ? 'Nome da pessoa' : c.conta.split('@')[0];
    apelido.setAttribute('aria-label', 'Nome na TV');
    apelido.addEventListener('change', async () => {
      try {
        const r2 = await chamar('POST', '/api/perfil/nome', { conta: c.conta, nome: apelido.value });
        mostrar($('statusPerfil'), `Na TV este perfil aparece como “${r2.nome}”.`);
        c.nome = apelido.value.trim(); c.mostrar = r2.nome;
      } catch (e) { apelido.value = c.nome || ''; mostrar($('statusPerfil'), textoErro(e)); }
    });
    const escolher = document.createElement('input');
    escolher.type = 'file'; escolher.accept = 'image/jpeg,image/png,image/webp'; escolher.hidden = true;
    escolher.addEventListener('change', async () => {
      const a = escolher.files[0];
      escolher.value = '';
      if (!a) return;
      try {
        await enviarComProgresso(`/api/perfil/foto?${q}`, a, (p) => mostrar($('statusPerfil'), `Enviando… ${Math.round(p * 100)}%`));
        mostrar($('statusPerfil'), 'Foto trocada. Ela aparece na TV quando a tela inicial for aberta de novo.');
      } catch (e) { mostrar($('statusPerfil'), textoErro(e)); }
      carregarPerfis();
    });
    const enviar = document.createElement('button');
    enviar.type = 'button'; enviar.className = 'botao-primario'; enviar.textContent = c.foto ? 'Trocar foto…' : 'Enviar foto…';
    enviar.addEventListener('click', () => escolher.click());
    linha.append(rosto, nome, apelido, escolher, enviar);
    if (c.foto) {
      const tirar = document.createElement('button');
      tirar.type = 'button'; tirar.className = 'link'; tirar.textContent = 'remover';
      tirar.addEventListener('click', async () => {
        try { await chamar('POST', `/api/perfil/foto/apagar?${q}`); mostrar($('statusPerfil'), 'Foto removida: a bolinha volta a mostrar a inicial.'); }
        catch (e) { mostrar($('statusPerfil'), textoErro(e)); }
        carregarPerfis();
      });
      linha.append(tirar);
    }
    // Apagar: só perfil local (conta Google sai pelas Configurações do Android). Pede o PIN de novo (sessão elevada,
    // o mesmo quadro das contas de TV): o confirmar mostra o campo de PIN quando a TV responde "precisaPin".
    if (c.local) {
      const apagar = document.createElement('button');
      apagar.type = 'button'; apagar.className = 'botao-perigo'; apagar.textContent = 'Apagar';
      apagar.addEventListener('click', async () => {
        const ok = await confirmar(`Apagar o perfil “${c.mostrar || c.nome || apelido.value.trim()}”?`,
          'Somem os favoritos, o histórico, a foto e o nome desta pessoa na TV. As contas Google não mudam.',
          'Apagar', () => chamar('POST', '/api/profile/delete', { conta: c.conta }));
        if (ok) { mostrar($('statusPerfil'), 'Perfil apagado.'); carregarPerfis(); }
      });
      linha.append(apagar);
    }
    lista.appendChild(linha);
  }
}

// Adicionar pessoa (perfil sem conta Google). Com perfil de criança ativo ou a tela inicial trancada, a TV pede o PIN
// de novo: aí o mesmo quadro de confirmar pergunta o PIN e tenta outra vez.
$('formPerfilLocal').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const campo = $('nomePerfilLocal');
  const nome = campo.value.trim();
  if (!nome) { mostrar($('statusPerfil'), 'Digite o nome da pessoa.'); campo.focus(); return; }
  const criar = () => chamar('POST', '/api/profile/create', { nome });
  let r = null;
  try { r = await criar(); } catch (e) {
    if (!(e instanceof PrecisaPin)) { mostrar($('statusPerfil'), textoErro(e)); return; }
    r = await confirmar('Adicionar pessoa',
      'Com o perfil de criança ativo ou a tela inicial trancada, criar um perfil pede o PIN.', 'Adicionar', criar, false);
  }
  if (!r) return;
  campo.value = '';
  mostrar($('statusPerfil'), 'Perfil criado. Ele já aparece na TV.');
  carregarPerfis();
});

// ---------- acessos ----------

async function carregarRegistro() {
  const lista = $('listaRegistro');
  const atual = novoPedido('registro');   // item 379: limpar só com a resposta na mão, e só a da última carga
  try {
    const r = await chamar('GET', '/api/registro');
    if (!atual()) return;
    lista.replaceChildren();
    if (!r.itens.length) { const p = document.createElement('p'); p.className = 'aviso'; p.textContent = 'Nenhum acesso ainda.'; lista.appendChild(p); }
    for (const i of r.itens) {
      const linha = document.createElement('div');
      linha.className = 'linha-registro';
      const quando = document.createElement('span');
      quando.className = 'quando';
      quando.textContent = new Date(i.quando).toLocaleString(undefined) + ' · ' + i.ip;
      const oque = document.createElement('span');
      oque.textContent = `${i.acao}: ${i.resultado}`;
      linha.append(quando, oque);
      lista.appendChild(linha);
    }
  } catch (e) {
    if (!atual()) return;
    const p = document.createElement('p'); p.className = 'erro'; p.textContent = textoErro(e); lista.replaceChildren(p);
  }
}

// ---------- TV ao vivo: contas do player (PainelWeb.tvContas; passo 4 do player universal) ----------

function ajustarFormTv() {
  const xt = $('tvTipo').value === 'xtream';
  $('tvEndereco').placeholder = xt ? 'Servidor (ex.: http://servidor:8080)' : 'Link da lista (http:// ou https://)';
  $('tvUsuario').hidden = !xt;
  $('tvSenha').hidden = !xt;
  $('tvReservas').hidden = !xt;
}
$('tvTipo').addEventListener('change', ajustarFormTv);

async function carregarTv() {
  const lista = $('listaContasTv');
  const atual = novoPedido('tv');   // item 379: limpar só com a resposta na mão, e só a da última carga
  try {
    const r = await chamar('GET', '/api/tv/contas');
    if (!atual()) return;
    lista.replaceChildren();
    // Versão da Play enxuta (PlayPolicy.Power.LIVE_TV_LISTS): o cartão das contas de TV ao vivo some.
    lista.closest('.cartao').hidden = r.existe === false;
    if (r.existe === false) return;
    if (!r.contas.length) {
      const p = document.createElement('p'); p.className = 'aviso';
      p.textContent = 'Nenhuma conta ainda. Sem conta, o cartão "TV" não aparece na tela inicial.';
      lista.appendChild(p);
    }
    for (const c of r.contas) {
      const linha = document.createElement('div');
      linha.className = 'linha-registro';
      const info = document.createElement('span');
      // textContent: nome e servidor vêm do que foi digitado, nunca viram HTML.
      info.textContent = `${c.nome} · ${c.tipo === 'xtream' ? 'Xtream' : 'lista'} · ${c.servidor}` + (c.temGuia ? ' · guia próprio' : '') + (c.temGuiaExtra ? ' · 2º guia' : '') + (c.reservas ? ` · ${c.reservas} reserva(s)` : '');
      const apagar = document.createElement('button');
      apagar.type = 'button'; apagar.className = 'botao-perigo'; apagar.textContent = 'Apagar';
      apagar.addEventListener('click', async () => {
        const somem = c.agendados > 0 ? ` Agendamentos que serão cancelados junto: ${c.agendados}.` : '';
        const ok = await confirmar(`Apagar a conta "${c.nome}"?`, 'Os canais dela somem do player da TV. Para voltar, é preciso cadastrar de novo.' + somem,
          'Apagar', () => chamar('POST', '/api/tv/contas/apagar', { id: c.id }));
        if (ok) { mostrar($('statusTv'), 'Conta apagada.'); carregarTv(); }
      });
      linha.append(info, apagar);
      lista.appendChild(linha);
    }
    $('formContaTv').querySelector('button[type=submit]').disabled = r.contas.length >= r.maximo;
  } catch (e) {
    if (!atual()) return;
    const p = document.createElement('p'); p.className = 'erro'; p.textContent = textoErro(e); lista.replaceChildren(p);
  }
}

$('formContaTv').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const corpo = {
    tipo: $('tvTipo').value, nome: $('tvNome').value.trim(), endereco: $('tvEndereco').value.trim(),
    usuario: $('tvUsuario').value.trim(), senha: $('tvSenha').value, guia: $('tvGuia').value.trim(), guiaExtra: $('tvGuiaExtra').value.trim(),
    reservas: $('tvReservas').value.trim(),
  };
  if (!corpo.endereco) { mostrar($('statusContaTv'), 'Falta o endereço.'); return; }
  const r = await confirmar('Cadastrar a conta na TV?', 'Fica cifrada na TV. Depois, use "Testar e recarregar canais" para ver se ela funciona.',
    'Cadastrar', () => chamar('POST', '/api/tv/contas', corpo));
  if (r) {
    for (const id of ['tvNome', 'tvEndereco', 'tvUsuario', 'tvSenha', 'tvGuia', 'tvGuiaExtra', 'tvReservas']) $(id).value = '';
    mostrar($('statusContaTv'), 'Conta cadastrada.');
    carregarTv();
  }
});

$('btnCarregarTv').addEventListener('click', async () => {
  const b = $('btnCarregarTv');
  b.disabled = true;
  mostrar($('statusTv'), 'Baixando a lista e o guia de cada conta (pode levar até um minuto)...');
  try {
    const r = await chamar('POST', '/api/tv/carregar');
    bloqueioCarregado = false;   // canais novos: a lista de "Escolher canais bloqueados" é lida de novo ao abrir
    const semCanal = r.contas.filter((c) => c.canais === 0).length;
    mostrar($('statusTv'), `${r.canais} canais, ${r.comGuia} com programação agora (${(r.ms / 1000).toFixed(1)} s).` +
      (semCanal ? ` ${semCanal} conta(s) sem nenhum canal: confira o link, o usuário e a senha.` : ''));
  } catch (e) { mostrar($('statusTv'), textoErro(e)); }
  b.disabled = false;
});

// ---------- AdGuard DNS (conta do dono; AdGuardTv.kt) ----------

let adgServicos = new Set();
let adgFimPausa = 0;
let adgFamiliaDaTv = null;

/** O controle dos pais como está na tela (serviços em ordem, para comparar com o da TV). */
function lerFamiliaAdGuard() {
  return { ligada: $('chkAdgFamilia').checked, youtubeSeguro: $('chkAdgYoutube').checked,
    buscaSegura: $('chkAdgBusca').checked, adulto: $('chkAdgAdulto').checked, servicos: [...adgServicos].sort() };
}

/**
 * Pausar, retomar e o fim da pausa (sozinho) também respondem com o estado inteiro: o que a pessoa marcou e ainda não
 * salvou fica. Antes a lista voltava à da TV com as caixas ainda marcadas, e "Salvar" dizia "Salvo." sem bloquear o serviço.
 */
function desenharFamiliaAdGuard(f, gravou) {
  const mudou = !gravou && adgFamiliaDaTv !== null && JSON.stringify(lerFamiliaAdGuard()) !== adgFamiliaDaTv;
  const naTela = mudou ? lerFamiliaAdGuard() : null;
  const por = (x) => {
    $('chkAdgFamilia').checked = x.ligada; $('chkAdgYoutube').checked = x.youtubeSeguro;
    $('chkAdgBusca').checked = x.buscaSegura; $('chkAdgAdulto').checked = x.adulto;
    adgServicos = new Set(x.servicos);
    for (const c of $('servicosAdGuard').querySelectorAll('input')) c.checked = adgServicos.has(c.value);
  };
  por(f);
  adgFamiliaDaTv = JSON.stringify(lerFamiliaAdGuard());
  if (naTela) por(naTela);
  if (!$('servicosAdGuard').children.length) $('servicosAdGuard').textContent = f.servicos.join(', ');
}

function desenharAdGuard(r, gravou = false) {
  novoPedido('adguard');
  $('chaveAtualAdGuard').textContent = r.chave ? `(guardada: ${r.chave})` : '(nenhuma guardada)';
  // Pausa de 5 min (AdGuardPause.kt): a TV apaga a pausa quando o bloqueio volta. Passou da hora e ainda está aqui =
  // a TV ainda não conseguiu devolver (sem rede, alarme perdido): continua "pausado", com o botão de voltar a bloquear.
  const pausado = !!(r.ligada && r.pausaAte);
  clearTimeout(adgFimPausa);
  if (pausado) adgFimPausa = setTimeout(carregarAdGuard, Math.min(Math.max(r.pausaAte - Date.now() + 5000, 30000), 6 * 60000));
  $('btnLigarAdGuard').hidden = !r.chave || (r.ligada && r.dnsAtivo) || pausado;
  $('btnPausarAdGuard').hidden = !(r.ligada && r.dnsAtivo) || pausado;
  $('btnRetomarAdGuard').hidden = !pausado;
  $('btnEsquecerAdGuard').hidden = !r.chave;
  $('familiaAdGuard').hidden = !r.ligada;
  $('estadoAdGuard').textContent = !r.chave ? 'Sem chave.'
    : !r.ligada ? 'Chave guardada. Falta ligar a TV.'
    : pausado && r.pausaAte <= Date.now() ? 'O bloqueio ainda não voltou: a TV segue tentando sozinha.'
    : pausado ? `Bloqueio pausado até ${new Date(r.pausaAte).toLocaleTimeString(localPainel(), { hour: '2-digit', minute: '2-digit' })}.`
    : r.dnsAtivo ? 'Ligada: a internet da TV passa pelo AdGuard.'
    : 'Ligada à conta, mas a internet da TV não passa pelo AdGuard agora.';
  desenharFamiliaAdGuard(r.familia, gravou);
  if (r.sincronia && r.sincronia.resultado !== 'ok') mostrar($('statusAdGuard'), 'O controle dos pais não foi gravado no AdGuard da última vez.');
}

async function carregarResumoAdGuard() {
  const lista = $('dominiosAdGuard');
  try {
    const r = await chamar('GET', '/api/adguard/stats');
    $('resumoAdGuard').textContent = `Últimas 24 h: ${r.consultas} consultas, ${r.bloqueadas} bloqueadas (${r.porcento}%).`;
    lista.replaceChildren(...r.dominios.map((d) => {
      const li = document.createElement('li');
      li.textContent = `${d.nome}: ${d.consultas}` + (d.bloqueadas ? ` (${d.bloqueadas} bloqueadas)` : '');
      return li;
    }));
  } catch (e) { $('resumoAdGuard').textContent = textoErro(e); lista.replaceChildren(); }
}

async function carregarAdGuard() {
  const atual = novoPedido('adguard');
  try {
    const r = await chamar('GET', '/api/adguard');
    if (!atual()) return;
    desenharAdGuard(r);
    if (r.ligada) carregarResumoAdGuard(); else { $('resumoAdGuard').textContent = ''; $('dominiosAdGuard').replaceChildren(); }
  } catch (e) { if (atual()) mostrar($('statusAdGuard'), textoErro(e)); }
}

$('formAdGuard').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const chave = $('campoChaveAdGuard').value.trim();
  if (!chave) return;
  mostrar($('statusAdGuard'), 'Salvando…');
  try {
    desenharAdGuard(await chamar('POST', '/api/adguard/key', { chave }));
    $('campoChaveAdGuard').value = '';   // só some quando foi guardada: a volta à página apagava a chave pela metade
    mostrar($('statusAdGuard'), 'Salvo.');
  } catch (e) { mostrar($('statusAdGuard'), textoErro(e)); }
});

$('btnLigarAdGuard').addEventListener('click', async () => {
  mostrar($('statusAdGuard'), 'Ligando… (até 30 s)');
  try {
    const r = await chamar('POST', '/api/adguard/connect');
    desenharAdGuard(r);
    mostrar($('statusAdGuard'), r.resolveu ? 'Salvo.' : 'O AdGuard não respondeu; a TV voltou ao servidor de internet de antes.');
    if (r.ligada) carregarResumoAdGuard();
  } catch (e) { mostrar($('statusAdGuard'), textoErro(e)); }
});

// Pausar: com o controle dos pais ligado, a TV pede o PIN (o confirmar mostra o campo quando a resposta pede).
$('btnPausarAdGuard').addEventListener('click', async () => {
  const r = await confirmar('Pausar o bloqueio por 5 min',
    'Para quando um app ou site não abre. O bloqueio volta sozinho em 5 minutos.',
    'Pausar', () => chamar('POST', '/api/adguard/pause'), false);
  if (r) desenharAdGuard(r);
});

$('btnRetomarAdGuard').addEventListener('click', async () => {
  try { desenharAdGuard(await chamar('POST', '/api/adguard/resume')); } catch (e) { mostrar($('statusAdGuard'), textoErro(e)); }
});

$('btnServicosAdGuard').addEventListener('click', async () => {
  const caixa = $('servicosAdGuard');
  try {
    const r = await chamar('GET', '/api/adguard/services');
    caixa.replaceChildren(...r.servicos.map((s) => {
      const l = document.createElement('label');
      const c = document.createElement('input');
      c.type = 'checkbox'; c.value = s.id; c.checked = adgServicos.has(s.id);
      c.addEventListener('change', () => { if (c.checked) adgServicos.add(s.id); else adgServicos.delete(s.id); });
      l.append(c, ' ', s.nome);
      return l;
    }));
    $('btnServicosAdGuard').hidden = true;
  } catch (e) { mostrar($('statusAdGuard'), textoErro(e)); }
});

$('btnSalvarFamiliaAdGuard').addEventListener('click', () => confirmar('Salvar o controle dos pais', '', 'Salvar', async () => {
  desenharAdGuard(await chamar('POST', '/api/adguard/family', lerFamiliaAdGuard()), true);
  mostrar($('statusAdGuard'), 'Salvo.');
}, false));

$('btnEsquecerAdGuard').addEventListener('click', async () => {
  const r = await confirmar('Desligar o AdGuard na TV?',
    'O servidor de internet da TV volta ao de antes e a chave é apagada da TV. Na sua conta AdGuard nada muda: apague o servidor "Sofaly · …" no site, se quiser.',
    'Desligar', () => chamar('POST', '/api/adguard/forget'));
  if (r) { desenharAdGuard(r, true); $('resumoAdGuard').textContent = ''; $('dominiosAdGuard').replaceChildren(); }
});

// ---------- controle parental: escolher categorias e canais bloqueados, categorias infantis (PanelParental.kt) ----------

let bloqueioCarregado = false;

// Um item que liga e desliga: botão com aria-pressed + o estado em texto (cor sozinha não basta).
function itemAlternavel(nome, contagem, marcado, rotuloEstado, aoClicar) {
  const b = document.createElement('button');
  b.type = 'button';
  b.className = 'botao-secundario alternar';
  b.setAttribute('aria-pressed', String(!!marcado));
  const n = document.createElement('span'); n.className = 'alternar-nome'; n.textContent = contagem == null ? nome : `${nome} (${contagem})`;
  b.append(n);
  if (marcado && rotuloEstado) { const s = document.createElement('span'); s.className = 'aviso-curto'; s.textContent = rotuloEstado; b.append(s); }
  b.addEventListener('click', aoClicar);
  return b;
}

// [corpo.marked] = como deve ficar: a TV pode ter mudado depois que esta lista foi lida, e só inverter liberaria o canal.
// Grava com o PIN: tenta direto (a sessão pode já estar liberada) e, se pedir, abre a confirmação do PIN uma vez.
async function alternarParental(corpo) {
  mostrar($('statusBloqueio'), '');
  try { return await chamar('POST', '/api/parental/toggle', corpo); }
  catch (e) {
    if (!(e instanceof PrecisaPin)) { mostrar($('statusBloqueio'), textoErro(e)); return null; }
    return await confirmar('Confirme o PIN', 'Esta opção pede o PIN do painel.', 'Confirmar', () => chamar('POST', '/api/parental/toggle', corpo), false);
  }
}

function desenharBloqueio(r) {
  if (r.vazio) { mostrar($('statusBloqueio'), 'nenhum canal: cadastre uma conta em Configurações › Assistir e use "Testar e recarregar canais"'); }
  const linhas = r.categorias.map((c) => {
    const bloco = document.createElement('div');
    bloco.className = 'linha-canal';
    const b = itemAlternavel(c.nome, c.canais, c.bloqueada, 'bloqueada', async () => {
      const x = await alternarParental({ tipo: 'grupo', valor: c.nome, marked: !c.bloqueada });
      if (!x) return;
      if (x.limite) { mostrar($('statusBloqueio'), 'limite de bloqueios atingido'); return; }
      carregarBloqueio();
    });
    const ver = document.createElement('button');
    ver.type = 'button'; ver.className = 'link'; ver.textContent = 'Canais';
    ver.setAttribute('aria-expanded', 'false');
    const lista = document.createElement('div');
    lista.className = 'canais-da-categoria'; lista.hidden = true;
    ver.addEventListener('click', async () => {
      const abrir = lista.hidden;
      lista.hidden = !abrir; ver.setAttribute('aria-expanded', String(abrir));
      if (abrir) await carregarCanaisDaCategoria(c.nome, lista);
    });
    bloco.append(b, ver, lista);
    return bloco;
  });
  $('listaBloqueio').replaceChildren(...linhas);
  $('listaInfantis').replaceChildren(...r.infantis.map((c) => itemAlternavel(c.nome, c.tv + c.filmes + c.series, c.marcada, null, async () => {
    const x = await alternarParental({ tipo: 'infantil', valor: c.nome, marked: !c.marcada });
    if (!x) return;
    if (x.limite) { mostrar($('statusBloqueio'), 'categoria adulta não pode ser infantil'); return; }
    carregarBloqueio();
  })));
}

// "Ver mais" (14/12/2026): a resposta vem em páginas de 300 (PanelParental.kt); a caixa lembra quantos já mostra
// (data-ate), e marcar um canal recarrega a mesma quantidade. Antes o painel parava nos 300 primeiros.
const CANAIS_POR_PAGINA = 300;
async function carregarCanaisDaCategoria(grupo, caixa) {
  const vale = novoPedido('canais:' + grupo);   // bloquear dois canais seguidos: vale a última leitura
  try {
    const ate = Number(caixa.dataset.ate) || CANAIS_POR_PAGINA;
    const r = await chamar('GET', '/api/parental/channels?grupo=' + encodeURIComponent(grupo) + '&ate=' + ate);
    if (!vale()) return;
    const itens = r.canais.map((c) => itemAlternavel(c.nome, null, c.bloqueado || r.bloqueadaInteira,
      r.bloqueadaInteira ? 'bloqueado pela categoria' : 'bloqueado', async () => {
        if (r.bloqueadaInteira) { mostrar($('statusBloqueio'), 'a categoria inteira está bloqueada'); return; }
        const x = await alternarParental({ tipo: 'canal', valor: c.id, marked: !c.bloqueado });
        if (!x) return;
        if (x.limite) { mostrar($('statusBloqueio'), 'limite de bloqueios atingido'); return; }
        await carregarCanaisDaCategoria(grupo, caixa);
      }));
    if (r.total > r.canais.length && r.canais.length >= ate) {
      const mais = document.createElement('button');
      mais.type = 'button'; mais.className = 'link'; mais.textContent = 'Ver mais';
      mais.addEventListener('click', async () => {
        caixa.dataset.ate = String(ate + CANAIS_POR_PAGINA);
        await carregarCanaisDaCategoria(grupo, caixa);
      });
      itens.push(mais);
    }
    caixa.replaceChildren(...itens);
  } catch (e) { if (vale()) mostrar($('statusBloqueio'), textoErro(e)); }
}

async function carregarBloqueio() {
  const vale = novoPedido('bloqueio');
  try { const r = await chamar('GET', '/api/parental/categories'); if (!vale()) return; desenharBloqueio(r); bloqueioCarregado = !r.vazio; }
  catch (e) { mostrar($('statusBloqueio'), textoErro(e)); }
}

$('detBloqueio').addEventListener('toggle', () => { if ($('detBloqueio').open && !bloqueioCarregado) { mostrar($('statusBloqueio'), 'carregando os canais…'); carregarBloqueio().then(() => { if ($('statusBloqueio').textContent === 'carregando os canais…') mostrar($('statusBloqueio'), ''); }); } });
// ---------- DNS privado da TV (PanelDns.kt; mesma função da tela DnsActivity) ----------

function desenharDns(r) {
  novoPedido('dns');
  $('estadoDns').textContent = r.rotulo;
  const linhas = [];
  const opcao = (nome, host, ativo, escolher, remover) => {
    const l = document.createElement('div');
    l.className = 'linha-dns';
    const b = document.createElement('button');
    b.type = 'button';
    b.className = ativo ? 'botao-primario' : 'botao-secundario';
    b.textContent = host ? `${nome}: ${host}` : nome;
    b.disabled = ativo;
    // Qual está em uso: a bolinha é só CSS, então o leitor de tela precisa ouvir "pressionado".
    b.setAttribute('aria-pressed', String(!!ativo));
    b.id = `dnsOpcao${linhas.length}`;
    b.addEventListener('click', escolher);
    l.append(b);
    if (remover) {
      const x = document.createElement('button');
      x.type = 'button'; x.className = 'link'; x.textContent = 'Remover';
      x.setAttribute('aria-describedby', b.id);   // "Remover" sozinho não diz qual servidor
      x.addEventListener('click', remover);
      l.append(x);
    }
    return l;
  };
  const usa = (h) => r.modo === 'host' && String(r.host).toLowerCase() === h.toLowerCase();
  linhas.push(opcao('Automático', '', r.modo === 'auto', () => escolherDns({ modo: 'auto' })));
  linhas.push(opcao('Desligado', '', r.modo === 'off', () => escolherDns({ modo: 'off' })));
  for (const s of r.publicos) linhas.push(opcao(s.nome, s.host, usa(s.host), () => escolherDns({ modo: 'host', host: s.host })));
  for (const s of r.meus) {
    linhas.push(opcao(s.nome, s.host, usa(s.host), () => escolherDns({ modo: 'host', host: s.host }),
      usa(s.host) ? null : () => removerDns(s.host)));
  }
  $('listaDns').replaceChildren(...linhas);
}

async function carregarDns() {
  const atual = novoPedido('dns');
  try { const r = await chamar('GET', '/api/dns'); if (atual()) desenharDns(r); }
  catch (e) { if (atual()) mostrar($('statusDns'), textoErro(e)); }
}

async function escolherDns(corpo) {
  mostrar($('statusDns'), '');
  const r = await confirmar('DNS privado', '',
    'Trocar', () => chamar('POST', '/api/dns', corpo), false);
  if (!r) return false;
  desenharDns(r);
  mostrar($('statusDns'), r.voltou ? 'O novo servidor não respondeu. Voltei para o anterior.' : 'Pronto.');
  return !r.voltou;
}

async function removerDns(host) {
  const r = await confirmar('Remover', host, 'Remover', () => chamar('POST', '/api/dns/remove', { host }));
  if (r) desenharDns(r);
}

// Resolve um nome de verdade pela rede da TV (mesmo teste da tela da TV). Pode levar até ~9 s; por isso POST (prazo maior).
$('btnTestarDns').addEventListener('click', async () => {
  const b = $('btnTestarDns');
  b.disabled = true;
  mostrar($('statusDns'), 'Testando…');
  try {
    const r = await chamar('POST', '/api/dns/test', {});
    mostrar($('statusDns'), r.ms == null
      ? 'Nenhum nome resolveu. Escolha outro servidor ou Automático.'
      : `Resolveu em ${r.ms} ms, ${!r.cripto ? 'sem criptografia' : r.tls ? 'TLS ativo' : 'sem TLS no momento'}`);
  } catch (e) { mostrar($('statusDns'), textoErro(e)); }
  b.disabled = false;
});

$('formDns').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const host = $('campoEnderecoDns').value.trim();
  if (!host) return;
  // Cancelou ou o servidor não respondeu: o endereço digitado fica, para corrigir sem digitar tudo de novo.
  if (await escolherDns({ modo: 'host', host, nome: $('campoNomeDns').value.trim() })) { $('campoEnderecoDns').value = ''; $('campoNomeDns').value = ''; }
});

// ---------- roteador UniFi (só leitura; UnifiCliente.kt) ----------

const TIPOS_APARELHO = { WIRED: 'cabo', WIRELESS: 'Wi-Fi', VPN: 'VPN', TELEPORT: 'Teleport' };
let certLido = null;

/**
 * Põe no campo o valor da TV, menos quando a pessoa mudou o campo e ainda não gravou: uma resposta de outra ação (ligar
 * uma chave, a pergunta de 3 em 3 s, um erro) apagava o que estava digitado. [gravou]: o que está no campo foi aceito agora.
 */
function campoDaTv(campo, valor, gravou = false) {
  const intocado = campo.value === (campo.dataset.daTv === undefined ? '' : campo.dataset.daTv);
  if (gravou || intocado) campo.value = valor;
  campo.dataset.daTv = gravou || intocado ? campo.value : valor;   // o que ficou no campo: o navegador pode arrumar o texto
}

function desenharRoteador(r, gravado = {}) {
  novoPedido('roteador');
  campoDaTv($('campoEnderecoRoteador'), r.endereco || '', 'endereco' in gravado);
  if ('chave' in gravado) $('campoChaveRoteador').value = '';
  $('chaveAtualRoteador').textContent = r.chave ? `(guardada: ${r.chave})` : '(nenhuma guardada)';
  $('certAtualRoteador').textContent = r.certificado ? `Confirmado: ${r.certificado}` : 'Nenhum certificado confirmado ainda.';
  $('chkRoteadorLigado').checked = r.ligado;
  $('chkRoteadorAviso').checked = r.avisoNovos;
  $('infoConhecidos').textContent = r.avisoNovos ? `${r.conhecidos} aparelho(s) já conhecidos.` : '';
  $('certNovoRoteador').hidden = true;
}

async function carregarRoteador() {
  const atual = novoPedido('roteador');
  try {
    const r = await chamar('GET', '/api/roteador');
    if (!atual()) return;
    desenharRoteador(r);
    if (r.pronto) carregarAparelhos(false);
    else { $('listaAparelhos').replaceChildren(); $('estadoRoteador').textContent = faltaRoteador(r); }
  } catch (e) { if (atual()) mostrar($('statusRoteador'), textoErro(e)); }
}

function faltaRoteador(r) {
  if (!r.endereco) return 'Falta o endereço do roteador.';
  if (!r.chave) return 'Falta a chave de API.';
  if (!r.certificado) return 'Falta confirmar o certificado.';
  if (!r.ligado) return 'A leitura está desligada.';
  return '';
}

async function carregarAparelhos(atualizar) {
  const lista = $('listaAparelhos');
  $('estadoRoteador').textContent = 'Lendo o roteador…';
  try {
    const r = await chamar('GET', '/api/roteador/aparelhos' + (atualizar ? '?atualizar=1' : ''));
    $('estadoRoteador').textContent = `Roteador respondendo em ${r.respostaMs} ms` + (r.versao ? ` · UniFi Network ${r.versao}` : '') +
      ` · ${r.aparelhos.length} aparelho(s) · lido às ${new Date(r.em).toLocaleTimeString(localPainel())}`;
    lista.replaceChildren();
    for (const a of r.aparelhos) {
      const linha = document.createElement('div');
      linha.className = 'linha-registro';
      const nome = document.createElement('span');
      nome.textContent = a.nome;
      const det = document.createElement('span');
      det.className = 'quando';
      const desde = a.desde ? ' · desde ' + new Date(a.desde).toLocaleString(localPainel()) : '';
      det.textContent = [a.ip, TIPOS_APARELHO[a.tipo] || a.tipo, a.mac].filter(Boolean).join(' · ') + desde;
      linha.append(nome, det);
      lista.appendChild(linha);
    }
  } catch (e) {
    lista.replaceChildren();
    $('estadoRoteador').textContent = textoErro(e);
  }
}

async function salvarRoteador(corpo, texto) {
  mostrar($('statusRoteador'), 'Salvando…');
  try {
    const r = await chamar('POST', '/api/roteador/config', corpo);
    desenharRoteador(r, corpo);
    mostrar($('statusRoteador'), texto || 'Salvo.');
    if (r.pronto) carregarAparelhos(true); else $('estadoRoteador').textContent = faltaRoteador(r);
  } catch (e) { mostrar($('statusRoteador'), textoErro(e)); carregarRoteador(); }
}

$('formRoteador').addEventListener('submit', (ev) => {
  ev.preventDefault();
  const corpo = {};
  const end = $('campoEnderecoRoteador').value.trim();
  if (end) corpo.endereco = end;
  const chave = $('campoChaveRoteador').value.trim();
  if (chave) corpo.chave = chave;
  if (!Object.keys(corpo).length) { mostrar($('statusRoteador'), 'Preencha o endereço e/ou a chave.'); return; }
  salvarRoteador(corpo);
});
$('chkRoteadorLigado').addEventListener('change', (ev) => salvarRoteador({ ligado: ev.target.checked }));
$('chkRoteadorAviso').addEventListener('change', (ev) => salvarRoteador({ avisoNovos: ev.target.checked },
  ev.target.checked ? 'Ligado. A primeira leitura só anota os aparelhos de agora; o recado vem para os que aparecerem depois.' : 'Desligado.'));
$('btnAtualizarAparelhos').addEventListener('click', () => carregarAparelhos(true));

const TEXTO_RECONECTAR = {
  esperando_tv: 'Aperte OK no controle da TV para confirmar (ou Cancelar).',
  cancelado: 'Cancelado na TV.',
  fazendo: 'Pedindo ao roteador…',
  feito: 'Feito: a TV sai do Wi-Fi e volta em alguns segundos. Depois, toque em Diagnosticar de novo.',
  falhou: 'Não deu certo',
};

$('btnReconectarTv').addEventListener('click', async () => {
  const st = $('statusReconectar');
  $('btnReconectarTv').disabled = true;   // dois toques abriam dois acompanhamentos, um apagando o texto do outro
  try {
    let r = await chamar('POST', '/api/roteador/reconectar');
    mostrar(st, TEXTO_RECONECTAR[r.estado] || r.estado);
    // Acompanha até a TV responder (a confirmação fecha sozinha em 45 s).
    for (let i = 0; i < 30 && (r.estado === 'esperando_tv' || r.estado === 'fazendo'); i++) {
      await new Promise((ok) => setTimeout(ok, 2000));
      try { r = await chamar('GET', '/api/roteador/reconectar'); } catch (e) { continue; }   // a TV pode sumir da rede por uns segundos
      mostrar(st, (TEXTO_RECONECTAR[r.estado] || r.estado) + (r.estado === 'falhou' && r.detalhe ? `: ${(window.traduzirPainel && window.traduzirPainel(r.detalhe)) || r.detalhe}` : ''));
    }
  } catch (e) { mostrar(st, textoErro(e)); }
  finally { $('btnReconectarTv').disabled = false; }
});

$('btnWifiTv').addEventListener('click', async () => {
  const dicas = $('dicasWifiTv');
  const atual = novoPedido('wifiTv');   // dois toques seguidos não dobram as dicas (item 379)
  dicas.replaceChildren();
  $('estadoWifiTv').textContent = 'Medindo…';
  try {
    const w = await chamar('GET', '/api/roteador/wifi-tv');
    if (!atual()) return;
    dicas.replaceChildren();
    if (!w.noWifi) { $('estadoWifiTv').textContent = 'A TV não está no Wi-Fi (no cabo ou desconectada): nada a ajustar no Wi-Fi.'; return; }
    const partes = [`Sinal ${w.dbm} dBm`];
    if (w.banda) partes.push(`${w.banda.replace('.', ',')} GHz`);
    if (w.mbps > 0) partes.push(`link ${w.mbps} Mbps`);
    if (w.pontoDeAcesso) {
      const ap = w.pontoDeAcesso;
      partes.push(`ligada em ${ap.nome}${ap.modelo ? ' (' + ap.modelo + ')' : ''}`);
      for (const r of ap.radios) {
        const det = [r.canal != null ? `canal ${r.canal}` : '', r.larguraMhz ? `${r.larguraMhz} MHz` : '',
          r.retransmissoesPct != null ? `${Math.round(r.retransmissoesPct)}% retransmissões` : ''].filter(Boolean).join(', ');
        if (det) partes.push(`${r.ghz.replace('.', ',')} GHz: ${det}`);
      }
    } else if (!w.achadaNoRoteador) partes.push('a TV não apareceu na lista do roteador (sem dados do ponto de acesso)');
    if (w.peloRoteador) {
      const r = w.peloRoteador;
      const visto = [r.sinalDbm != null ? `${r.sinalDbm} dBm` : '', r.banda ? `${r.banda.replace('.', ',')} GHz` : '',
        r.canal != null ? `canal ${r.canal}` : '', r.txMbps ? `${r.txMbps}/${r.rxMbps} Mbps` : '',
        r.satisfacao != null ? `nota ${r.satisfacao}/100` : ''].filter(Boolean).join(', ');
      if (visto) partes.push(`o roteador vê: ${visto}`);
    } else if (w.falhaApiAntiga) partes.push(`sinal pelo roteador indisponível (${w.falhaApiAntiga})`);
    $('estadoWifiTv').textContent = partes.join(' · ');
    const lista = w.dicas.length ? w.dicas : ['Wi-Fi da TV está bom: nada a ajustar.'];
    for (const d of lista) { const li = document.createElement('li'); li.textContent = d; dicas.appendChild(li); }
  } catch (e) { if (atual()) $('estadoWifiTv').textContent = textoErro(e); }
});

$('btnLerCert').addEventListener('click', async () => {
  $('certNovoRoteador').hidden = true;
  mostrar($('statusRoteador'), 'Lendo o certificado (a chave não vai junto)…');
  try {
    const c = await chamar('POST', '/api/roteador/certificado');
    certLido = c.impressao;
    $('certNovoTexto').textContent = `SHA-256: ${c.impressao}\nEmitido para: ${c.emitidoPara}\nVálido até: ${new Date(c.validoAte).toLocaleDateString(localPainel())}`;
    $('certNovoRoteador').hidden = c.igualAoConfirmado;
    mostrar($('statusRoteador'), c.igualAoConfirmado ? 'É o mesmo certificado já confirmado.' : 'Confira a impressão antes de confiar.');
  } catch (e) { mostrar($('statusRoteador'), textoErro(e)); }
});

$('btnConfiarCert').addEventListener('click', async () => {
  try {
    const r = await chamar('POST', '/api/roteador/confiar', { impressao: certLido });
    desenharRoteador(r);
    mostrar($('statusRoteador'), 'Certificado confirmado.');
    if (r.pronto) carregarAparelhos(true); else $('estadoRoteador').textContent = faltaRoteador(r);
  } catch (e) { mostrar($('statusRoteador'), textoErro(e)); }
});

$('btnEsquecerRoteador').addEventListener('click', async () => {
  const r = await confirmar('Esquecer o roteador?', 'Apaga o endereço, a chave guardada, o certificado e a lista de aparelhos conhecidos.',
    'Esquecer', () => chamar('POST', '/api/roteador/esquecer'));
  if (r) { desenharRoteador(r, { endereco: '', chave: '' }); $('listaAparelhos').replaceChildren(); $('estadoRoteador').textContent = faltaRoteador(r); }
});

// ---------- Claude pela internet (McpServidor.kt + TunelTailscale.kt) ----------

let qrMcpAtual = null;
let timerMcp = null;
function desenharMcp(r, gravado = {}) {
  novoPedido('mcp');   // uma pergunta mais velha que ainda está no ar não desenha por cima desta resposta
  $('chkMcpLigado').checked = r.ligado;
  $('chkMcpRede').checked = r.rede;
  campoDaTv($('campoAtalhos'), (r.atalhos || '').replace(/\r\n?/g, '\n'), 'atalhos' in gravado);
  $('estadoMcp').textContent = r.ligado ? 'Ligado.' : 'Desligado.';
  $('passoTitulo').textContent = r.passo.titulo;
  // Uma linha por nó de texto: o tradutor (i18n.js) troca nó por nó, e o texto da TV vem com várias frases numa string só.
  $('passoTexto').replaceChildren(...r.passo.texto.split('\n').flatMap((l, i) => (i ? ['\n', l] : [l])));
  const qr = r.passo.qr;
  $('passoQr').hidden = !qr;
  $('passoLink').hidden = !qr;
  if (qr && qr !== qrMcpAtual) $('passoQr').src = '/api/mcp/qr?t=' + Date.now();
  if (qr) $('passoLink').href = qr;
  qrMcpAtual = qr;
  $('estadoGoogle').textContent = r.google ? 'Ligado: só entra conta Google de um perfil da TV.' : 'Desligado: o login usa o PIN do painel.';
  $('loginsMcp').textContent = r.logins + ' login(s) ativo(s).' + (r.conta ? ' Conta Tailscale: ' + r.conta + '.' : '');
  // Enquanto a aba está aberta e falta um passo, confere de novo a cada 3 s.
  clearTimeout(timerMcp);
  // Só com a página à vista: a consulta renova a sessão, e com a aba do navegador escondida ela nunca venceria.
  // Ao voltar a ficar visível, o visibilitychange (fim do arquivo) recomeça.
  faltaPassoMcp = r.passo.id !== 'pronto' && r.passo.id !== 'desligado';
  agendarMcp();
}
let faltaPassoMcp = false;
function agendarMcp() {
  if (faltaPassoMcp && abaAberta('claude') && document.visibilityState === 'visible') timerMcp = setTimeout(carregarMcp, 3000);
}

async function carregarMcp() {
  clearTimeout(timerMcp);
  const atual = novoPedido('mcp');
  try {
    const r = await chamar('GET', '/api/mcp');
    if (atual()) desenharMcp(r);
  } catch (e) {
    if (!atual()) return;
    $('estadoMcp').textContent = textoErro(e);
    agendarMcp();   // uma resposta perdida no Wi-Fi não encerra a espera do próximo passo
  }
}

async function salvarMcp(corpo, texto) {
  mostrar($('statusMcp'), 'Salvando…');
  try { desenharMcp(await chamar('POST', '/api/mcp/config', corpo), corpo); mostrar($('statusMcp'), texto || 'Salvo.'); setTimeout(carregarMcp, 4000); }
  catch (e) { mostrar($('statusMcp'), textoErro(e)); carregarMcp(); }
}

/**
 * Ligar o que abre a TV para fora (MCP, rede Tailscale, atalhos) pede o PIN de novo (PainelWeb.mcpConfig): passa pelo
 * quadro de confirmação, que mostra o campo de PIN quando precisa. Cancelou: desmarca a caixa. Desligar não pergunta.
 */
async function abrirMcp(corpo, titulo, texto, ok, caixa) {
  mostrar($('statusMcp'), '');
  const r = await confirmar(titulo, texto, 'Ligar', () => chamar('POST', '/api/mcp/config', corpo));
  if (r) { desenharMcp(r, corpo); mostrar($('statusMcp'), ok); setTimeout(carregarMcp, 4000); }
  else { if (caixa) caixa.checked = false; carregarMcp(); }
}

$('chkMcpLigado').addEventListener('change', (ev) => {
  if (!ev.target.checked) { salvarMcp({ ligado: false }); return; }
  abrirMcp({ ligado: true }, 'Ligar o acesso pelo Claude?',
    'A TV passa a responder pela internet (Tailscale Funnel). Quem entrar precisa do PIN.', 'Ligado.', ev.target);
});
$('formAtalhos').addEventListener('submit', (ev) => {
  ev.preventDefault();
  const atalhos = $('campoAtalhos').value;
  if (!atalhos.trim()) { salvarMcp({ atalhos }, 'Atalhos apagados.'); return; }
  abrirMcp({ atalhos }, 'Salvar os atalhos?',
    'Apps da TV vão alcançar esses aparelhos pela rede Tailscale.', 'Atalhos salvos. O túnel reinicia em alguns segundos.', null);
});
$('chkMcpRede').addEventListener('change', (ev) => {
  if (!ev.target.checked) { salvarMcp({ rede: false }, 'Desligado.'); return; }
  abrirMcp({ rede: true }, 'Abrir pela rede Tailscale?',
    'O painel passa a abrir pelos aparelhos da sua conta Tailscale (ainda pede o PIN).', 'Ligado. O túnel reinicia em alguns segundos.', ev.target);
});
$('formMcp').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const chave = $('campoChaveMcp').value.trim();
  if (!chave.startsWith('tskey-')) { mostrar($('statusMcp'), 'Cole a chave inteira (começa com tskey-).'); return; }
  // Guardar a chave pede o PIN de novo (como instalar e desinstalar).
  const r = await confirmar('Guardar a chave do Tailscale?', 'A TV entra na sua rede Tailscale e publica só o MCP na internet.',
    'Guardar', () => chamar('POST', '/api/mcp/config', { chave }));
  if (r) { $('campoChaveMcp').value = ''; desenharMcp(r); mostrar($('statusMcp'), 'Chave guardada. O túnel sobe em alguns segundos.'); setTimeout(carregarMcp, 8000); }
});
$('formGoogle').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const id = $('campoGoogleId').value.trim(), segredo = $('campoGoogleSegredo').value.trim();
  // Trocar a segurança do login pede o PIN de novo; ao ligar, os logins atuais são revogados.
  const r = await confirmar(id ? 'Ligar o login pela conta Google?' : 'Voltar ao login com PIN?',
    id ? 'Os logins atuais são revogados: cada app entra de novo, agora com a conta Google.' : 'O login volta a pedir o PIN do painel.',
    'Salvar', () => chamar('POST', '/api/mcp/config', { google_id: id, google_segredo: segredo }));
  if (r) { $('campoGoogleSegredo').value = ''; desenharMcp(r); }
});
$('btnRevogarMcp').addEventListener('click', () => salvarMcp({ revogar: true }, 'Logins revogados: o Claude pede o PIN de novo.'));
$('btnEsquecerMcp').addEventListener('click', async () => {
  const r = await confirmar('Esquecer o Tailscale?', 'A TV sai da rede Tailscale. Para voltar, cole uma chave nova.',
    'Esquecer', () => chamar('POST', '/api/mcp/config', { esquecer: true }));
  if (r) desenharMcp(r);
});

// ---------- envio com progresso (instalar APK e aba Arquivos) ----------

/**
 * Manda um arquivo inteiro como corpo do POST, mostrando o progresso. fetch() não informa o progresso do envio,
 * por isso XMLHttpRequest. O arquivo vai cru (sem multipart): o launcher grava direto no disco.
 */
function enviarComProgresso(url, arquivo, aoProgresso) {
  return new Promise((resolve, reject) => {
    const x = new XMLHttpRequest();
    x.open('POST', url);
    x.setRequestHeader('X-Painel', '1');
    x.setRequestHeader('Content-Type', 'application/octet-stream');
    // Caça 10/12/2026: rede que trava sem cair deixava o envio em "Enviando…" até o navegador desistir (minutos).
    // Sem nenhum byte novo por 60 s, aborta com a mesma mensagem da conexão caída. Para quando o envio termina:
    // dali em diante quem demora é a TV (instalando, gravando), e isso não é rede parada.
    const CAIU = 'A conexão com a TV caiu no meio do envio (rede, ou a TV recusou o arquivo).';
    let parado = null;
    const vigiar = () => { clearTimeout(parado); parado = setTimeout(() => { x.abort(); reject(new Error(CAIU)); }, 60000); };
    x.upload.onprogress = (ev) => { vigiar(); if (ev.lengthComputable && aoProgresso) aoProgresso(ev.loaded / ev.total); };
    x.upload.onload = () => clearTimeout(parado);
    x.onloadend = () => clearTimeout(parado);
    vigiar();
    x.onload = () => {
      let dados = {};
      try { dados = JSON.parse(x.responseText); } catch (e) { /* sem corpo */ }
      if (x.status === 401) { mostrarEntrar('Sessão expirada: entre de novo.'); reject(new Error('Sessão expirada.')); return; }
      if (x.status === 403 && dados.precisaPin) { reject(new PrecisaPin(dados.erro)); return; }
      if (x.status < 200 || x.status >= 300) { const e = new Error(erroAmigavel(x.status, dados.erro)); e.dados = dados; reject(e); return; }
      resolve(dados);
    };
    // A TV fecha a conexão quando recusa no meio (sem espaço, nome repetido) ou quando a rede cai.
    x.onerror = () => reject(new Error(CAIU));
    x.send(arquivo);
  });
}

/** A sessão já tem o PIN confirmado nos últimos 5 min? Senão, pede ANTES de mandar um arquivo grande à toa. */
async function exigirPinRecente() {
  await atualizarEstado();
  if (!ultimoEstado.elevada) throw new PrecisaPin('confirme o PIN');
}

function tamanhoLegivel(b) {
  if (!Number.isFinite(b) || b < 0) return '—';   // campo ausente: traço, nunca "NaN KB"
  if (b < 1024) return b + ' B';
  const u = ['KB', 'MB', 'GB', 'TB'];
  let i = -1;
  do { b /= 1024; i++; } while (b >= 1024 && i < u.length - 1);
  return b.toLocaleString(localPainel(), { maximumFractionDigits: b < 10 ? 1 : 0 }) + ' ' + u[i];
}

// ---------- instalar APK ----------

$('arquivoApk').addEventListener('change', async (ev) => {
  const arquivo = ev.target.files[0];
  ev.target.value = '';
  if (!arquivo) return;
  if (!/\.(apk|apks|xapk)$/i.test(arquivo.name)) { mostrar($('statusApps'), 'Escolha um arquivo .apk, .apks ou .xapk.'); return; }
  const emUso = await tvEmUso();
  const r = await confirmar('Instalar ' + arquivo.name + '?',
    `Instala (ou atualiza) o app na TV, sem pedir confirmação lá (${tamanhoLegivel(arquivo.size)}). ` +
    'Só instale apps de fonte confiável: eles podem pedir permissões.' +
    (emUso ? ` Atenção: a TV está em uso agora (${emUso}); atualizar um app que está aberto fecha ele.` : ''),
    'Instalar', async () => {
      await exigirPinRecente();
      return enviarComProgresso('/api/apps/instalar?nome=' + encodeURIComponent(arquivo.name), arquivo, (f) =>
        mostrar($('progressoModal'), f < 1 ? `Enviando… ${Math.round(f * 100)}%` : 'Instalando na TV…'));
    });
  if (!r) return;
  // Caça 10/12/2026: resposta cortada pela rede (200 sem o JSON inteiro) virava "undefined undefined instalado.".
  if (!r.nome) { mostrar($('statusApps'), textoErro(RESPOSTA_INCOMPLETA())); carregarApps(); return; }
  mostrar($('statusApps'), `${r.nome} ${r.versao} instalado.`);
  carregarApps().then(() => mostrar($('statusApps'), `${r.nome} ${r.versao} instalado.`));
});

// ---------- permissões ----------

let permAtual = 0;   // resposta atrasada de um app aberto antes não sobrescreve o atual

function fecharPermissoes() { permAtual++; $('modalPerm').hidden = true; }
// Esc fecha o quadro Detalhes (o de confirmar tem o próprio Cancelar e pode estar no meio de uma ação).
document.addEventListener('keydown', (ev) => { if (ev.key === 'Escape' && !$('modalPerm').hidden && $('modal').hidden) fecharPermissoes(); });
$('btnFecharPerm').addEventListener('click', fecharPermissoes);

async function abrirPermissoes(a) {
  const meu = ++permAtual;
  $('tituloPerm').textContent = a.nome;
  $('avisoPerm').textContent = 'Carregando…';
  mostrar($('statusPerm'), '');
  $('listaPerm').replaceChildren();
  $('modalPerm').hidden = false;
  try {
    const base = '/api/apps/' + encodeURIComponent(a.pacote);
    const [f, p] = await Promise.all([chamar('GET', base + '/ficha'), chamar('GET', base + '/permissoes')]);
    if (meu !== permAtual) return;
    desenharPermissoes(a, p);
    $('listaPerm').prepend(desenharFicha(f), acoesDoApp(a));
  } catch (e) {
    if (meu === permAtual) $('avisoPerm').textContent = textoErro(e);
  }
}

function linhaPerm(rotulo, nome, direita) {
  const l = document.createElement('div');
  l.className = 'linha-perm';
  const info = document.createElement('div');
  info.className = 'info';
  const n = document.createElement('span'); n.className = 'nome'; n.textContent = rotulo;
  const t = document.createElement('span'); t.className = 'pacote'; t.textContent = nome;
  info.append(n, t);
  l.append(info, direita);
  return l;
}

function estadoTexto(sim, textoSim, textoNao) {
  const s = document.createElement('span');
  s.className = sim ? 'estado-sim' : 'estado-nao';
  s.textContent = sim ? textoSim : textoNao;
  return s;
}

/** Uma caixa de escolha que, ao mudar, chama a TV; se der errado, volta ao valor de antes e mostra o motivo. */
function escolha(opcoes, valor, aoMudar, travada) {
  const sel = document.createElement('select');
  for (const [v, t] of opcoes) { const o = document.createElement('option'); o.value = v; o.textContent = t; sel.appendChild(o); }
  sel.value = valor;
  sel.disabled = !!travada;
  let anterior = valor;
  sel.addEventListener('change', async () => {
    sel.disabled = true;
    mostrar($('statusPerm'), 'Aplicando…');
    try {
      await aoMudar(sel.value);
      anterior = sel.value;
      mostrar($('statusPerm'), 'Feito.');
    } catch (e) {
      sel.value = anterior;
      mostrar($('statusPerm'), textoErro(e));
    } finally {
      sel.disabled = false;
    }
  });
  return sel;
}

/** A ficha do app: o que faz, o risco de ocultar ou desinstalar, papéis e quem depende dele. */
function desenharFicha(f) {
  const c = document.createElement('div');
  c.className = 'ficha';
  const topo = document.createElement('div');
  topo.className = 'selos';
  topo.appendChild(selo(f.risco, 'risco-' + f.risco.replace(/\s+/g, '-')));
  if (f.sistema) topo.appendChild(selo('sistema'));
  const d = document.createElement('p'); d.textContent = f.descricao;
  const q = document.createElement('p'); q.className = 'aviso';
  q.textContent = 'Se esconder ou desinstalar: ' + f.efeito;
  c.append(topo, d, q);
  const lista = (titulo, itens) => {
    if (!itens.length) return;
    const h = document.createElement('h3'); h.textContent = titulo; c.appendChild(h);
    const ul = document.createElement('ul');
    for (const t of itens) { const li = document.createElement('li'); li.textContent = t; ul.appendChild(li); }
    c.appendChild(ul);
  };
  if (f.espaco) {
    const e = document.createElement('p'); e.className = 'aviso-curto';
    e.textContent = `Espaço: app ${tamanhoLegivel(f.espaco.app)} · dados ${tamanhoLegivel(f.espaco.dados)} (cache ${tamanhoLegivel(f.espaco.cache)})`;
    c.appendChild(e);
  }
  lista('O que ele faz nesta TV agora', f.papeis);
  lista('Quem depende dele (pela TV)', f.usadoPor.map((u) => `${u.nome} — ${u.como}`));
  lista('Quem depende dele (pela lista)', f.dependentesConhecidos);
  const fonte = document.createElement('p'); fonte.className = 'aviso-curto';
  // Cada pedaço no seu nó: o tradutor do painel troca nó por nó (a fonte é curta demais para trocar no meio da frase).
  const deOnde = document.createElement('span'); deOnde.textContent = f.fonte;
  fonte.append('Fonte da descrição: ', deOnde);
  const lidos = document.createElement('p'); lidos.className = 'aviso-curto';
  lidos.textContent = 'Papéis e dependências "pela TV" são lidos do aparelho agora.';
  c.append(fonte, lidos);
  return c;
}

function desenharPermissoes(a, p) {
  const lista = $('listaPerm');
  lista.replaceChildren();
  const base = '/api/apps/' + encodeURIComponent(a.pacote);
  $('avisoPerm').textContent = p.podeMudar
    ? 'Negar uma permissão fecha o app se ele estiver aberto. "O app pede" devolve a decisão para quem estiver na TV.'
    : 'Este app é protegido: o sistema ou o Sofaly dependem dele. As permissões aparecem só para consulta.';

  const titulo = (t) => { const h = document.createElement('h3'); h.textContent = t; lista.appendChild(h); };

  titulo(`Permissões que se trocam (${p.perigosas.length})`);
  if (!p.perigosas.length) { const x = document.createElement('p'); x.className = 'aviso'; x.textContent = 'Nenhuma: este app não pede localização, microfone, câmera, contatos etc.'; lista.appendChild(x); }
  for (const perm of p.perigosas) {
    const direita = document.createElement('div');
    direita.className = 'acoes';
    const est = estadoTexto(perm.concedida, 'concedida', 'negada');
    const sel = escolha([['padrao', 'O app pede'], ['conceder', 'Sempre permitir'], ['negar', 'Sempre negar']], perm.politica,
      async (v) => {
        // Conceder pede o PIN de novo (PainelWeb.mudarPermissao): passa pelo quadro de confirmação.
        if (v === 'conceder') {
          const ok = await confirmar('Sempre permitir?', `${perm.rotulo}: o app passa a ter isso sem perguntar.`, 'Permitir',
            () => chamar('POST', base + '/permissao', { permissao: perm.nome, acao: v }));
          if (!ok) throw new Error('Cancelado.');
        } else await chamar('POST', base + '/permissao', { permissao: perm.nome, acao: v });
        // "O app pede" não muda o que já estava concedido; "sempre" muda.
        if (v === 'conceder') { est.className = 'estado-sim'; est.textContent = 'concedida'; }
        if (v === 'negar') { est.className = 'estado-nao'; est.textContent = 'negada'; }
      }, !p.podeMudar);
    direita.append(est, sel);
    lista.appendChild(linhaPerm(perm.rotulo, perm.nome, direita));
  }

  if (p.especiais.length) {
    titulo(`Acessos especiais (${p.especiais.length})`);
    for (const esp of p.especiais) {
      const direita = document.createElement('div');
      direita.className = 'acoes';
      const est = estadoTexto(esp.estado === 'permitido', 'permitido', esp.estado === 'desconhecido' ? '?' : 'negado');
      const sel = escolha([['padrao', 'Padrão'], ['permitir', 'Permitir'], ['negar', 'Negar']],
        esp.padrao ? 'padrao' : (esp.estado === 'permitido' ? 'permitir' : 'negar'),
        async (v) => {
          // Permitir pede o PIN de novo (PainelWeb.mudarEspecial).
          if (v === 'permitir') {
            const ok = await confirmar('Permitir?', `${esp.rotulo}: é um poder grande para um app.`, 'Permitir',
              () => chamar('POST', base + '/especial', { op: esp.op, acao: v }));
            if (!ok) throw new Error('Cancelado.');
          } else await chamar('POST', base + '/especial', { op: esp.op, acao: v });
          if (v !== 'padrao') { const s = v === 'permitir'; est.className = s ? 'estado-sim' : 'estado-nao'; est.textContent = s ? 'permitido' : 'negado'; }
        }, !p.podeMudar);
      direita.append(est, sel);
      lista.appendChild(linhaPerm(esp.rotulo, esp.op, direita));
    }
  }

  if (p.outras.length) {
    const d = document.createElement('details');
    const s = document.createElement('summary');
    s.textContent = `Outras ${p.outras.length} permissões (o Android concede na instalação; só consulta)`;
    d.appendChild(s);
    for (const o of p.outras) d.appendChild(linhaPerm(o.rotulo, o.nome, estadoTexto(o.concedida, 'concedida', 'não concedida')));
    lista.appendChild(d);
  }
}

// ---------- arquivos ----------

let pastaAtual = '';
let itensPasta = [];
let livreBytes = 0;
let pastaPedido = 0;

function juntar(pasta, nome) { return pasta ? pasta + '/' + nome : nome; }

async function abrirPasta(caminho) {
  const meu = ++pastaPedido;
  mostrar($('statusArquivos'), 'Carregando…');
  try {
    const r = await chamar('GET', '/api/arquivos?caminho=' + encodeURIComponent(caminho));
    if (meu !== pastaPedido) return;
    // Cada item leva o próprio caminho: quem age sobre ele (apagar, mover, baixar, tocar) não depende de qual pasta a
    // página está mostrando na hora do toque, que pode ter mudado enquanto um quadro estava aberto.
    itensPasta = r.itens.map((i) => ({ ...i, caminho: juntar(r.caminho, i.nome) }));
    pastaAtual = r.caminho;
    livreBytes = r.livre;
    desenharTrilha();
    desenharArquivos(r, itensPasta);
  } catch (e) {
    if (meu !== pastaPedido) return;
    // A lista na tela continua sendo a de pastaAtual: num erro de rede ela NÃO muda (mudava para a raiz com a lista
    // antiga na tela, e enviar ou criar pasta ia para o lugar errado). Pasta que sumiu na TV: mostra a de cima.
    if (e.status === 404 && caminho) await abrirPasta(caminho.includes('/') ? caminho.slice(0, caminho.lastIndexOf('/')) : '');
    if (pastaPedido === meu || e.status === 404) mostrar($('statusArquivos'), textoErro(e));
  }
}

function desenharTrilha() {
  const t = $('trilha');
  t.replaceChildren();
  const partes = pastaAtual ? pastaAtual.split('/') : [];
  const pedacos = [['Memória interna', '']];
  partes.forEach((p, i) => pedacos.push([p, partes.slice(0, i + 1).join('/')]));
  pedacos.forEach(([nome, caminho], i) => {
    if (i > 0) { const sep = document.createElement('span'); sep.textContent = '›'; t.appendChild(sep); }
    if (i === pedacos.length - 1) {
      const s = document.createElement('span'); s.className = 'atual'; s.textContent = nome; t.appendChild(s);
    } else {
      const b = document.createElement('button'); b.textContent = nome; b.addEventListener('click', () => abrirPasta(caminho)); t.appendChild(b);
    }
  });
}

function desenharArquivos(r, itens) {
  const lista = $('listaArquivos');
  lista.replaceChildren();
  $('espacoArquivos').textContent = `Livre na TV: ${tamanhoLegivel(r.livre)} de ${tamanhoLegivel(r.total)}`;
  // Barra de espaço usado (v9): só a largura vai por propriedade CSS (a CSP não aceita style="" no HTML).
  const usado = r.total > 0 ? Math.min(100, Math.max(0, Math.round((1 - r.livre / r.total) * 100))) : 0;
  $('espacoArquivos').style.setProperty('--usado', usado + '%');
  mostrar($('statusArquivos'), !r.itens.length ? 'Pasta vazia.' : (r.cortado ? 'Pasta grande: mostrando os 2000 primeiros.' : ''));
  for (const it of itens) {
    const linha = document.createElement('div');
    linha.className = 'linha-app linha-arquivo';
    const tipo = document.createElement('span');
    tipo.className = 'tipo';
    const tp = it.pasta ? 'pasta' : tipoDoArquivo(it.nome);   // arquivos.js
    tipo.textContent = { pasta: '📁', imagem: '🖼️', video: '🎬', audio: '🎵', texto: '📝' }[tp] || '📄';
    const info = document.createElement('div');
    info.className = 'info';
    const nome = document.createElement('button');
    nome.type = 'button';
    nome.className = 'nome nome-arquivo' + (it.pasta ? ' pasta' : '') + (tp ? ' com-previa' : '');
    nome.textContent = it.nome;
    nome.id = 'arq-' + (++contaArquivos);
    nome.title = it.pasta ? 'Abrir a pasta' : tp ? 'Ver aqui' : 'Baixar';
    nome.addEventListener('click', () => {
      if (it.pasta) abrirPasta(it.caminho);
      else if (tp) abrirPrevia(it);
      else {
        // Link com download, como o botão "Baixar": se a TV responder com erro, a página do painel fica (com
        // location.href o navegador trocava o painel pelo JSON do erro).
        const a = document.createElement('a');
        a.href = '/api/arquivos/baixar?caminho=' + encodeURIComponent(it.caminho);
        a.setAttribute('download', it.nome);
        a.click();
      }
    });
    const det = document.createElement('span');
    det.className = 'pacote';
    det.textContent = (it.pasta ? 'pasta' : tamanhoLegivel(it.tamanho)) + ' · ' + new Date(it.modificado).toLocaleString(localPainel());
    info.append(nome, det);
    const acoes = document.createElement('div');
    acoes.className = 'acoes';
    if (tp === 'video' || tp === 'audio') {
      const ver = document.createElement('button');
      ver.type = 'button'; ver.className = 'botao-secundario'; ver.textContent = 'Ver na TV';
      nomearComItem(ver, nome);
      ver.addEventListener('click', async () => {
        try { await chamar('POST', '/api/arquivos/tocar', { caminho: it.caminho }); aviso('Tocando na TV.', 'ok'); }
        catch (e) { aviso(textoErro(e), 'erro'); }
      });
      acoes.appendChild(ver);
    }
    if (!it.pasta) {
      // Link comum: o navegador baixa direto da TV (com barra de progresso dele), sem passar o arquivo pela memória.
      const a = document.createElement('a');
      a.className = 'botao-secundario';
      a.textContent = 'Baixar';
      a.href = '/api/arquivos/baixar?caminho=' + encodeURIComponent(it.caminho);
      a.setAttribute('download', it.nome);
      nomearComItem(a, nome);
      acoes.appendChild(a);
    }
    const mais = document.createElement('button');
    mais.className = 'botao-secundario';
    mais.textContent = 'Organizar';
    mais.title = 'Renomear, mover ou apagar';
    nomearComItem(mais, nome);
    mais.addEventListener('click', () => organizarItem(it));   // arquivos.js
    acoes.appendChild(mais);
    linha.append(tipo, info, acoes);
    lista.appendChild(linha);
  }
}

// Leitor de tela: "Organizar" ou "Baixar" repetido em toda linha não diz de qual arquivo. O nome do botão passa a ser o
// texto dele (já traduzido) mais o nome do arquivo (aria-labelledby: sem texto novo para traduzir).
let contaArquivos = 0;
function nomearComItem(botao, nomeEl) {
  botao.id = nomeEl.id + '-b' + (++contaArquivos);
  botao.setAttribute('aria-labelledby', botao.id + ' ' + nomeEl.id);
}

async function apagarItem(it) {
  const caminho = it.caminho;
  const ok = await confirmar('Apagar ' + it.nome + '?',
    it.pasta ? 'Apaga a pasta e TUDO o que está dentro dela, na TV. Não tem volta.' : 'Apaga o arquivo da TV. Não tem volta.',
    'Apagar', () => chamar('POST', '/api/arquivos/apagar', { caminho }));
  if (ok) abrirPasta(pastaAtual);
}

$('formPasta').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const nome = $('nomePasta').value.trim();
  if (!nome) return;
  if (/[\/\\]/.test(nome) || nome === '.' || nome === '..') { mostrar($('statusArquivos'), 'Nome de pasta inválido.'); return; }
  try {
    await chamar('POST', '/api/arquivos/pasta', { pasta: pastaAtual, nome });
    $('nomePasta').value = '';
    abrirPasta(pastaAtual);
  } catch (e) {
    mostrar($('statusArquivos'), textoErro(e));
  }
});

$('arquivosEnviar').addEventListener('change', (ev) => {
  const arquivos = Array.from(ev.target.files);
  ev.target.value = '';
  enviarArquivos(arquivos);
});

// Arrastar arquivos do computador para a aba Arquivos envia para a pasta aberta (mesmo caminho do botão).
$('abaArquivos').addEventListener('dragover', (ev) => {
  if (![...((ev.dataTransfer || {}).types || [])].includes('Files')) return;
  ev.preventDefault();
  $('abaArquivos').dataset.soltar = 'Solte para enviar para ' + (pastaAtual ? pastaAtual.split('/').pop() : 'a memória interna');
  $('abaArquivos').classList.add('soltando');
});
$('abaArquivos').addEventListener('dragleave', (ev) => { if (ev.target === $('abaArquivos')) $('abaArquivos').classList.remove('soltando'); });
$('abaArquivos').addEventListener('drop', (ev) => {
  $('abaArquivos').classList.remove('soltando');
  if (!((ev.dataTransfer || {}).files || []).length) return;
  ev.preventDefault();
  // Pasta arrastada vem como "arquivo" de 0 byte sem tipo: o envio dela falharia; avisa em vez de mandar.
  const arquivos = [...ev.dataTransfer.files].filter((f) => f.size > 0 || f.type);
  if (arquivos.length < ev.dataTransfer.files.length) aviso('Pastas não são enviadas: arraste os arquivos de dentro delas.', 'erro');
  enviarArquivos(arquivos);
});

// Ideia 17 (estudo global 20/11): arrastar um vídeo, música ou foto para o Controle e ver na TV num gesto.
// Por quê: mostrar o vídeo da viagem era copiar para a TV e procurar o arquivo com a cruz. Como: foto vai como recado
// com foto (a mesma rota do cartão Foto); vídeo e música vão para a pasta Movies da TV e tocam no player do Sofaly.
const PASTA_NA_TV = 'Movies';
// Correção 20/11 (teste do Paulo): o arquivo solto FORA da seção do Controle (cabeçalho, menu, margem) caía no
// navegador, que abria o vídeo numa aba nova. Agora a página inteira recebe: na aba Arquivos, envia para a pasta
// aberta (ouvinte próprio dela); em qualquer outra aba, manda para a TV e toca.
const naAbaArquivos = (ev) => $('abaArquivos').contains(ev.target) && !$('abaArquivos').hidden;
document.addEventListener('dragover', (ev) => {
  if (![...((ev.dataTransfer || {}).types || [])].includes('Files')) return;
  ev.preventDefault();   // sem isto o navegador abre o arquivo ao soltar
  if (naAbaArquivos(ev)) return;
  $('abaControle').dataset.soltar = 'Solte para ver na TV';
  if (!$('abaControle').hidden) $('abaControle').classList.add('soltando');
});
document.addEventListener('dragleave', (ev) => { if (!ev.relatedTarget) $('abaControle').classList.remove('soltando'); });
document.addEventListener('drop', async (ev) => {
  if (![...((ev.dataTransfer || {}).types || [])].includes('Files')) return;
  ev.preventDefault();
  $('abaControle').classList.remove('soltando');
  if (naAbaArquivos(ev)) return;   // a aba Arquivos já tratou (envia para a pasta aberta)
  const f = (ev.dataTransfer.files || [])[0];
  if (f) await verNaTv(f);
});

async function verNaTv(f) {
  const tipo = tipoDoArquivo(f.name);   // arquivos.js
  try {
    if (tipo === 'imagem') {
      aviso('Mandando a foto…');
      await chamar('POST', '/api/extras/recado-foto', { imagem: await reduzir(f), texto: '' });   // extras.js
      aviso('A foto está na tela da TV.', 'ok');
    } else if (tipo === 'video' || tipo === 'audio') {
      try { await chamar('POST', '/api/arquivos/pasta', { pasta: '', nome: PASTA_NA_TV }); } catch (e) { /* já existe */ }
      // Sem "substituir": substituir apaga o antigo e pede o PIN de novo. Se o mesmo nome já está na TV, é o mesmo
      // vídeo arrastado de novo: toca o que já está lá, sem mandar outra vez.
      // Confere ANTES de mandar: a TV recusa nome repetido fechando a conexão no meio (vira "a conexão caiu").
      const r = await chamar('GET', '/api/arquivos?caminho=' + encodeURIComponent(PASTA_NA_TV));
      const jaEsta = (r.itens || []).some((i) => i.nome === f.name);
      if (!jaEsta) {
        const url = '/api/arquivos/enviar?pasta=' + encodeURIComponent(PASTA_NA_TV) + '&nome=' + encodeURIComponent(f.name);
        try {
          await enviarComProgresso(url, f, (p) => avisoProgresso('verNaTv', `Mandando ${f.name} · ${Math.round(p * 100)}%`, p));
        } finally { fimProgresso('verNaTv'); }
      }
      await chamar('POST', '/api/arquivos/tocar', { caminho: juntar(PASTA_NA_TV, f.name) });
      aviso('Tocando na TV.', 'ok');
    } else {
      aviso('Esse tipo de arquivo não abre na TV. Vídeo, música ou foto, sim.', 'erro');
    }
  } catch (e) { aviso(textoErro(e), 'erro'); }
}

async function enviarArquivos(arquivos) {
  if (!arquivos.length) return;
  const total = arquivos.reduce((s, f) => s + f.size, 0);
  const status = $('statusArquivos');
  if (total > livreBytes) { mostrar(status, `Não cabe: são ${tamanhoLegivel(total)} e a TV tem ${tamanhoLegivel(livreBytes)} livres.`); return; }
  const destino = pastaAtual;
  const existentes = new Set(itensPasta.map((i) => i.nome));
  const repetidos = arquivos.filter((f) => existentes.has(f.name));
  let substituir = false;
  if (repetidos.length) {
    substituir = await confirmar('Substituir?',
      `Já existe(m) na pasta: ${repetidos.map((f) => f.name).join(', ')}. Substituir pelos novos?`, 'Substituir',
      // Substituir apaga o antigo: o launcher pede o PIN de novo (PainelWeb.enviarArquivo). O quadro mostra o campo.
      async () => { await exigirPinRecente(); return true; });
    if (!substituir) return;
  }
  let feitos = 0;
  for (const [i, f] of arquivos.entries()) {
    const url = '/api/arquivos/enviar?pasta=' + encodeURIComponent(destino) + '&nome=' + encodeURIComponent(f.name) +
      (substituir && existentes.has(f.name) ? '&substituir=1' : '');
    try {
      await enviarComProgresso(url, f, (p) =>
        mostrar(status, `Enviando ${i + 1} de ${arquivos.length}: ${f.name} — ${Math.round(p * 100)}%`));
      feitos++;
    } catch (e) {
      // Primeiro a lista (com o que já chegou), depois o motivo: ao contrário, o "Carregando…" apagava o erro.
      if (pastaAtual === destino) await abrirPasta(destino);
      mostrar(status, `${f.name}: ${textoErro(e)}`);
      return;
    }
  }
  if (pastaAtual === destino) await abrirPasta(destino);   // já foi para outra pasta: não puxa a pessoa de volta
  mostrar(status, `${feitos} arquivo(s) enviado(s).`);
}

// ---------- ações do app (no Detalhes) ----------

function acoesDoApp(a) {
  const c = document.createElement('div');
  c.className = 'acoes acoes-app';
  const base = '/api/apps/' + encodeURIComponent(a.pacote);
  const botao = (texto, classe, fazer) => {
    const b = document.createElement('button');
    b.className = classe; b.textContent = texto;
    b.addEventListener('click', async () => {
      b.disabled = true;
      try { const msg = await fazer(); if (msg) mostrar($('statusPerm'), msg); } catch (e) { mostrar($('statusPerm'), textoErro(e)); } finally { b.disabled = false; }
    });
    c.appendChild(b);
  };
  if (a.abrivel) botao('Abrir na TV', 'botao-secundario', async () => {
    const emUso = await tvEmUso();
    if (emUso && !(await confirmar('Abrir ' + a.nome + '?', `A TV está em uso agora (${emUso}). Abrir troca o que está na tela.`, 'Abrir', async () => true))) return '';
    await chamar('POST', base + '/abrir', {}); return a.nome + ' aberto na TV.';
  });
  if (!a.protegido) botao('Parar', 'botao-secundario', async () => {
    const emUso = await tvEmUso();
    const ok = await confirmar('Parar ' + a.nome + '?', 'Fecha o app à força (como "Forçar parada"). Ele volta ao normal quando for aberto de novo.' +
      (emUso ? ` A TV está em uso agora (${emUso}).` : ''), 'Parar', () => chamar('POST', base + '/parar', {}), false);
    return ok ? a.nome + ' parado.' : '';
  });
  if (!a.protegido && !a.sistema) botao('Limpar dados', 'botao-perigo', async () => {
    const ok = await confirmar('Limpar os dados de ' + a.nome + '?',
      'Apaga login, configurações e downloads do app, como se tivesse acabado de instalar. Não tem volta.', 'Limpar dados',
      () => chamar('POST', base + '/limpar', {}));
    return ok ? 'Dados de ' + a.nome + ' apagados.' : '';
  });
  return c;
}

// ---------- controle: foto da tela e teclas ----------

let fotoTimer = null;
let fotoUrl = null;
let fotoPedindo = false;

let fotoRapidaAte = 0;   // logo depois de uma tecla, a foto vem mais rápido (700 ms) para ver o efeito
function pararFoto() { if (fotoTimer) { clearTimeout(fotoTimer); fotoTimer = null; } }
function fotoRapida() { fotoRapidaAte = Date.now() + 6000; }

/**
 * O papel vê a tela da TV? O convite de um dia é só o controle e abrir apps (PapeisPainel.kt: GET /api/tela/foto não é
 * dele). Sem isto a página pedia a foto a cada 2 s, a TV recusava sempre e a área da tela mostrava o erro (caça 03/12).
 */
function veATela() { return document.body.dataset.papel !== 'convidado'; }

/** Pede uma foto a cada 2 s, só com a aba Controle aberta e o navegador visível (sem ninguém olhando, custo zero). */
async function atualizarFoto() {
  pararFoto();
  if ($('abaControle').hidden || $('telaPainel').hidden || !veATela()) return;
  if (!$('videoControle').hidden) return;   // vídeo ao vivo no lugar da foto (controle.js): nada de foto por cima
  if (document.visibilityState === 'visible' && !fotoPedindo) {
    fotoPedindo = true;
    try {
      // Prazo (09/12/2026): sem ele, uma foto que travou no meio deixava fotoPedindo ligado e a tela parava de atualizar.
      const r = await fetch('/api/tela/foto', { credentials: 'same-origin', cache: 'no-store', signal: prazo(8000) });
      if (r.status === 401) { mostrarEntrar('Sessão expirada: entre de novo.'); return; }
      if (!r.ok) { const d = await r.json().catch(() => ({})); throw new Error(erroAmigavel(r.status, d.erro)); }
      const foto = await r.blob();
      if (!$('videoControle').hidden) return;   // o vídeo ao vivo começou enquanto a foto vinha: não fica por cima dele
      const url = URL.createObjectURL(foto);
      $('fotoTela').onerror = () => {   // veio algo que não é imagem: mostra o aviso em vez do ícone quebrado
        $('fotoTela').hidden = true; $('semFoto').hidden = false; $('semFoto').textContent = 'A foto da tela não chegou inteira. Tentando de novo…';
      };
      $('fotoTela').src = url;
      $('fotoTela').hidden = false;
      $('semFoto').hidden = true;
      if (fotoUrl) URL.revokeObjectURL(fotoUrl);
      fotoUrl = url;
      // Dois nós de texto: o rótulo sozinho casa com a tabela de traduções (i18n.js); grudado na hora, ficava em português.
      $('statusTela').replaceChildren(Date.now() < fotoRapidaAte ? 'Atualizando rápido' : 'Foto a cada 2 s',
        ' · ' + new Date().toLocaleTimeString(localPainel()));
    } catch (e) {
      if (!$('videoControle').hidden) return;
      // Sem foto (TV em espera, por exemplo): troca a imagem pelo motivo, em vez de mostrar uma imagem quebrada.
      $('fotoTela').hidden = true;
      $('semFoto').hidden = false;
      $('semFoto').textContent = textoErro(e);
      $('statusTela').textContent = '';
    } finally {
      fotoPedindo = false;
    }
  }
  fotoTimer = setTimeout(atualizarFoto, Date.now() < fotoRapidaAte ? 700 : 2000);
}
document.addEventListener('visibilitychange', () => {
  if (!$('abaControle').hidden) atualizarFoto();
  if (abaAberta('claude') && document.visibilityState === 'visible' && !$('telaPainel').hidden) carregarMcp();
  if (abaAberta('backup') && document.visibilityState === 'visible' && !$('telaPainel').hidden && !$('driveLogin').hidden) acompanharDrive();
  if (document.visibilityState === 'visible' && servicosEsperando && (abaAberta('config') || !$('telaPrimeira').hidden)) carregarServicos();
});

for (const b of document.querySelectorAll('[data-tecla]')) {
  b.addEventListener('click', async () => {
    try {
      await chamar('POST', '/api/tela/tecla', { tecla: b.dataset.tecla });
      mostrar($('statusControle'), '');
      fotoRapida();
      setTimeout(atualizarFoto, 400);   // mostra logo o efeito da tecla
    } catch (e) {
      mostrar($('statusControle'), textoErro(e));
      if (typeof aviso === 'function') aviso(textoErro(e), 'erro');   // fora da aba Controle (ex.: Início) o texto acima não aparece
    }
  });
}

$('formTexto').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  if ($('aoVivo').checked) return;   // ao vivo cada letra já foi (controle.js)
  const digitado = $('campoTexto').value;
  const t = paraTv(digitado);   // ideia 56: acento vai junto (pela acessibilidade da TV)
  if (!t) { mostrar($('statusControle'), 'texto inválido (até 500 caracteres, sem emoji nem quebra de linha)'); return; }
  try {
    await chamar('POST', '/api/tela/texto', { texto: t });
    if ($('campoTexto').value === digitado) $('campoTexto').value = '';   // o que foi digitado durante o envio fica
    mostrar($('statusControle'), '');
    setTimeout(atualizarFoto, 400);
  } catch (e) { mostrar($('statusControle'), textoErro(e)); }
});

$('formRecado').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const digitado = $('campoRecado').value, texto = digitado.trim();
  if (!texto) { mostrar($('statusControle'), 'Escreva o recado.'); return; }
  try {
    const r = await chamar('POST', '/api/recado', {
      texto, segundos: Number($('duracaoRecado').value), som: $('somRecado').checked });
    if ($('campoRecado').value === digitado) $('campoRecado').value = '';
    mostrar($('statusControle'), r.situacao === 'guardado'
      ? 'A tela da TV está apagada: o recado aparece quando ela ligar.'
      : r.situacao === 'segurado'
        ? 'O Não perturbe está segurando os avisos: o recado aparece num resumo quando ele acabar.'
        : 'Recado na tela da TV.');
    setTimeout(atualizarFoto, 600);   // a foto mostra o recado
  } catch (e) { mostrar($('statusControle'), textoErro(e)); }
});

// ---------- lugar do clima (LocalClima.kt na TV) ----------

function mostrarClima(c, gravou = false) {
  novoPedido('clima');
  // A TV usa o Wi-Fi primeiro; o endereço vale quando o Wi-Fi não dá a posição (e antes do IP da internet).
  $('estadoClima').textContent = (c.fixo ? `cadastrado: ${c.fixo.descricao}` : 'nenhum cadastrado (a TV se acha pelo Wi-Fi ou pela internet)') +
    (c.usado ? ` · última posição usada: ${c.usado.lat.toFixed(3)}, ${c.usado.lon.toFixed(3)}` : '');
  // campoDaTv: a volta à página não apaga o endereço digitado e ainda não salvo.
  const f = c.fixo || { cep: '', numero: '', nome: '' };
  campoDaTv($('cepClima'), f.cep || '', gravou); campoDaTv($('numeroClima'), f.numero || '', gravou);
  campoDaTv($('cidadeClima'), f.cep ? '' : (f.nome || ''), gravou);
}

async function carregarClima() {
  const atual = novoPedido('clima');
  try { const c = await chamar('GET', '/api/clima'); if (atual()) mostrarClima(c); }
  catch (e) { if (atual()) $('estadoClima').textContent = textoErro(e); }
}

// Os recados do cartão do clima vão no #statusClima, dentro dele (Sala 03/12, item 300: iam para o #statusControle,
// que fica na página Controle, e a pessoa não via nada).
$('formClima').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  try {
    mostrar($('statusClima'), 'Procurando o endereço…');
    // Sem CEP e com cidade: busca a cidade (qualquer país, ideia 40). Com CEP, o CEP vence (é mais preciso).
    const cep = $('cepClima').value.trim(), cidade = $('cidadeClima').value.trim();
    mostrarClima(await chamar('POST', '/api/clima', !cep && cidade ? { cidade } : { cep, numero: $('numeroClima').value.trim() }), true);
    mostrar($('statusClima'), 'Endereço salvo.');
  } catch (e) { mostrar($('statusClima'), textoErro(e)); }
});

$('btnClimaAuto').addEventListener('click', async () => {
  try {
    mostrarClima(await chamar('POST', '/api/clima', { automatico: true }), true);
    mostrar($('statusClima'), 'Endereço apagado: a TV se acha só pelo Wi-Fi ou pela internet.');
  } catch (e) { mostrar($('statusClima'), textoErro(e)); }
});

// ---------- Alto contraste (estudo global 20/11/2026, ideia 3) ----------
// Por quê: só a TV tinha. Para quê: quem enxerga pouco liga uma vez (na TV ou aqui) e vale em tudo. Como: a chave
// da TV vem no /api/estado; o "mais contraste" do aparelho (prefers-contrast) também liga, pelo CSS.
/**
 * Tema do sistema da TV (28/11/2026: Aconchego, Azulejos ou Vidro valem também no painel). O <html> ganha data-look e
 * cada ícone do sprite ganha a cor exclusiva dele em --cor-icone (a mesma da TV); o CSS decide onde ela aparece.
 */
function aplicarVisual(visual, cores) {
  const raiz = document.documentElement;
  if (visual) raiz.dataset.look = visual; else delete raiz.dataset.look;
  if (!cores) return;
  document.querySelectorAll('svg.i use').forEach((u) => {
    const id = (u.getAttribute('href') || '').replace('#i-', '');
    const svg = u.closest('svg');
    if (!svg || !cores[id]) return;
    svg.style.setProperty('--cor-icone', cores[id]);
    const ic = svg.parentElement && svg.parentElement.closest('.ic');
    if (ic) ic.style.setProperty('--cor-azulejo', cores[id]);
  });
}

function aplicarContraste(ligado) {
  if (ligado) document.documentElement.dataset.contraste = 'alto';
  else delete document.documentElement.dataset.contraste;
}

// ---------- Abas do Controle (ideia 11): uma coisa de cada vez embaixo do controle ----------
document.querySelectorAll('.abas-controle [role=tab]').forEach((aba) => {
  aba.addEventListener('click', () => {
    document.querySelectorAll('.abas-controle [role=tab]').forEach((b) => {
      const ativa = b === aba;
      b.setAttribute('aria-selected', String(ativa));
      $(b.dataset.painel).hidden = !ativa;
    });
  });
});
// Seletor de foto com a cara do painel: o nome do arquivo escolhido aparece ao lado do botão.
$('fotoExtras').addEventListener('change', (e) => {
  const f = e.target.files[0];
  $('nomeFotoExtras').textContent = f ? f.name : 'Nenhuma foto escolhida';
});

$('btnReiniciarTv').addEventListener('click', async () => {
  const emUso = await tvEmUso();
  const ok = await confirmar('Reiniciar a TV?', 'A TV desliga e liga de novo (cerca de 1 min). O painel volta sozinho depois.' +
    (emUso ? ` Atenção: a TV está em uso agora (${emUso}).` : ''), 'Reiniciar', () => chamar('POST', '/api/tv/reiniciar', {}));
  if (ok) mostrar($('statusControle'), 'Reiniciando… o painel volta em cerca de 1 min.');
});

// ---------- desligar sozinha (aba Controle) ----------

function rotuloMinutos(m) {
  if (!m) return 'Nunca';
  return m % 60 === 0 ? `Depois de ${m / 60} h sem usar` : `Depois de ${m} min sem usar`;
}

async function carregarAutoDesligar() {
  const sel = $('autoDesligar');
  const atual = novoPedido('autoDesligar');
  try {
    const r = await chamar('GET', '/api/tv/autodesligar');
    if (!atual()) return;   // a pessoa trocou enquanto a TV respondia: vale a troca
    sel.replaceChildren();
    for (const m of r.opcoes) {
      const o = document.createElement('option');
      o.value = String(m); o.textContent = rotuloMinutos(m); o.selected = m === r.minutos;
      sel.appendChild(o);
    }
    sel.dataset.gravado = String(r.minutos);
    $('statusDesligar').textContent = r.ultimoDesligamento
      ? 'Última vez que desligou sozinha: ' + new Date(r.ultimoDesligamento).toLocaleString(localPainel()) : '';
  } catch (e) { if (atual()) $('statusDesligar').textContent = textoErro(e); }
}

$('autoDesligar').addEventListener('change', async () => {
  novoPedido('autoDesligar');
  try {
    const r = await chamar('POST', '/api/tv/autodesligar', { minutos: Number($('autoDesligar').value) });
    $('autoDesligar').dataset.gravado = String(r.minutos);
    $('statusDesligar').textContent = 'Gravado: ' + rotuloMinutos(r.minutos).toLowerCase() + '.';
  } catch (e) {
    $('autoDesligar').value = $('autoDesligar').dataset.gravado;   // não gravou: a tela volta ao que vale na TV
    $('statusDesligar').textContent = textoErro(e);
  }
});

// ---------- histórico de rede (aba Rede) ----------

let horasRede = 24;

function duracaoLegivel(ms) {
  const min = Math.round(ms / 60000);
  if (min < 1) return 'menos de 1 min';
  if (min < 60) return `${min} min`;
  const h = Math.floor(min / 60), r = min % 60;
  return r ? `${h} h ${r} min` : `${h} h`;
}

function bloco(titulo, valor, classe) {
  const d = document.createElement('div');
  d.className = 'bloco-rede' + (classe ? ' ' + classe : '');
  const v = document.createElement('strong'); v.textContent = valor;
  const t = document.createElement('span'); t.textContent = titulo;
  d.append(v, t);
  return d;
}

function linhaSimples(quando, texto) {
  const linha = document.createElement('div');
  linha.className = 'linha-registro';
  const q = document.createElement('span'); q.className = 'quando'; q.textContent = quando;
  const o = document.createElement('span'); o.textContent = texto;
  linha.append(q, o);
  return linha;
}

function vazio(lista, texto) {
  const p = document.createElement('p'); p.className = 'aviso'; p.textContent = texto; lista.appendChild(p);
}

let ultimaRede = null;   // para redesenhar o gráfico quando a janela muda de tamanho, sem perguntar à TV
async function carregarRede() {
  const atual = novoPedido('rede');   // "7 dias" tocado antes de "24 h" responder: vale o último
  mostrar($('statusRede'), 'Carregando…');
  let r;
  try { r = await chamar('GET', '/api/rede/historico?horas=' + horasRede); } catch (e) { if (atual()) mostrar($('statusRede'), textoErro(e)); return; }
  if (!atual()) return;
  // Resposta sem o formato esperado (TV em versão diferente, corpo vazio): mesma mensagem dos outros erros.
  if (!r || !Array.isArray(r.amostras) || !r.resumo || !Array.isArray(r.quedas)) {
    mostrar($('statusRede'), textoErro(new TypeError('resposta sem amostras'))); return;
  }
  mostrar($('statusRede'), r.amostras.length ? '' :
    'Ainda sem medições: o Sofaly mede a cada ' + r.intervaloMin + ' min. Volte daqui a pouco.');
  const s = r.resumo;
  const cob = Math.max(s.coberturaMs, 1);
  const pct = s.coberturaMs ? Math.max(0, 100 * (1 - s.foraMs / cob)) : null;
  const res = $('resumoRede');
  res.replaceChildren(
    bloco('internet no ar (no tempo medido)', pct === null ? '—' : pct.toFixed(pct >= 99.95 || pct < 10 ? 0 : 1) + '%', pct !== null && pct < 99 ? 'ruim' : ''),
    bloco('quedas de internet', String(s.quedasInternet), s.quedasInternet ? 'ruim' : ''),
    bloco('quedas só da busca de endereços', String(s.quedasDns), s.quedasDns ? 'ruim' : ''),
    bloco('maior queda', s.maiorQuedaMs ? duracaoLegivel(s.maiorQuedaMs) : '—'),
    bloco('demora média (95% abaixo de)', s.latMedia === null ? '—' : `${s.latMedia} ms (${s.latP95} ms)`),
    bloco('sinal médio do Wi-Fi', s.dbmMedio === null ? '—' : `${s.dbmMedio} dBm`),
    bloco('tempo medido', duracaoLegivel(s.coberturaMs)),
  );
  ultimaRede = r;
  desenharGrafico(r);

  const lq = $('listaQuedas'); lq.replaceChildren();
  if (!r.quedas.length) vazio(lq, 'Nenhuma queda no período.');
  for (const q of r.quedas.slice().reverse()) {
    const tipo = q.tipo === 'dns' ? 'Busca de endereços falhava (internet ok)' : 'sem internet';
    const fim = q.aberta ? 'ainda agora' : new Date(q.fim).toLocaleTimeString(localPainel());
    lq.appendChild(linhaSimples(new Date(q.inicio).toLocaleString(localPainel()) + ' até ' + fim,
      `${tipo} · ${q.aberta ? 'em andamento' : duracaoLegivel(q.fim - q.inicio)}`));
  }
  // Ideia 37: um resumo por mês, 12 meses (o mês corrente só com os dias já terminados).
  const lm = $('listaMesesRede'); lm.replaceChildren();
  if (!(r.meses || []).length) vazio(lm, 'O primeiro mês aparece amanhã: a TV fecha um dia de cada vez.');
  for (const m of r.meses || []) {
    const [ano, mes] = m.mes.split('-').map(Number);
    const nome = new Date(ano, mes - 1, 1).toLocaleDateString(localPainel(), { month: 'long', year: 'numeric' });
    const medido = m.coberturaMs ? ` · medido ${duracaoLegivel(m.coberturaMs)} em ${m.dias} dia${m.dias === 1 ? '' : 's'}` : '';
    lm.appendChild(linhaSimples(nome, `${m.quedas} queda${m.quedas === 1 ? '' : 's'} de internet, ${m.foraMs ? duracaoLegivel(m.foraMs) : '0 min'} fora` +
      (m.quedasDns ? `, ${m.quedasDns} só da busca de endereços` : '') + medido));
  }
  const le = $('listaEventosRede'); le.replaceChildren();
  if (!r.eventos.length) vazio(le, 'Nenhum aviso no período.');
  for (const [t, txt] of r.eventos.slice().reverse().slice(0, 100)) le.appendChild(linhaSimples(new Date(t).toLocaleString(localPainel()), txt));
}

/** Uma barra por medição: altura = demora até a internet; cor = estado. Buracos (sem medição) ficam cinza. */
function desenharGrafico(r) {
  const c = $('graficoRede');
  const dpr = window.devicePixelRatio || 1;
  const larg = c.clientWidth || 600, alt = 160;
  c.width = Math.round(larg * dpr); c.height = Math.round(alt * dpr);
  const g = c.getContext('2d');
  g.setTransform(dpr, 0, 0, dpr, 0, 0);
  g.clearRect(0, 0, larg, alt);
  const css = getComputedStyle(document.documentElement);
  const cor = (n) => css.getPropertyValue(n).trim();
  const topo = 4, base = alt - 22, faixa = base - topo;
  const x = (t) => ((t - r.desde) / (r.agora - r.desde)) * larg;
  // Fundo "sem dados" e a régua de horas.
  g.fillStyle = cor('--superficie2'); g.fillRect(0, base + 4, larg, 6);
  g.fillStyle = cor('--texto-fraco'); g.font = '11px system-ui, sans-serif'; g.textAlign = 'center';
  const dias = r.agora - r.desde > 25 * 3600e3;   // do que veio na resposta, não do botão
  const passo = dias ? 24 * 3600e3 : 3 * 3600e3;
  const primeiro = Math.ceil(r.desde / passo) * passo;
  for (let t = primeiro; t <= r.agora; t += passo) {
    const d = new Date(t);
    const rot = dias ? d.toLocaleDateString(localPainel(), { weekday: 'short', day: '2-digit' }) : d.toLocaleTimeString(localPainel(), { hour: '2-digit', minute: '2-digit' });
    g.fillText(rot, Math.min(Math.max(x(t), 20), larg - 20), alt - 2);
  }
  const a = r.amostras;
  const buraco = 15 * 60e3;
  for (let i = 0; i < a.length; i++) {
    const [t, net, lat, dns] = a[i];
    const prox = i + 1 < a.length ? a[i + 1][0] : r.agora;
    const fim = Math.min(prox, t + buraco, r.agora);
    const x0 = x(t), w = Math.max(x(fim) - x0, 1);
    const estado = !net ? '--perigo' : dns < 0 ? '--alerta' : '--ok';
    g.fillStyle = cor(estado);
    g.fillRect(x0, base + 4, w, 6);   // faixa de estado
    const h = net ? Math.max(2, Math.min(lat, 300) / 300 * faixa) : faixa;
    g.globalAlpha = net ? 0.85 : 0.35;
    g.fillRect(x0, base - h, w, h);
    g.globalAlpha = 1;
  }
}

for (const b of document.querySelectorAll('.periodo')) {
  b.addEventListener('click', () => {
    horasRede = Number(b.dataset.horas);
    for (const o of document.querySelectorAll('.periodo')) o.classList.toggle('ativo', o === b);
    carregarRede();
  });
}
$('btnAtualizarRede').addEventListener('click', () => carregarRede());
window.addEventListener('resize', () => { if (ultimaRede && abaAberta('rede')) desenharGrafico(ultimaRede); });

// ---------- início ----------

// Aberto pelo QR da TV (Configurações > Acesso remoto > Entrar pelo celular): o endereço traz "#qr=<código>".
// Tira o código do endereço na hora (não fica no histórico nem vira nome de aba) e entra com ele, sem PIN.
/**
 * Tira "#qr=..." do endereço (sem deixar no histórico) e devolve { codigo, ir }. Ideia 43: o QR de uma linha das
 * Configurações da TV traz "&ir=<aba>[.<id do cartão>]" (DestinoPainel.kt) para abrir já na página certa.
 */
function pegarCodigoQr() {
  if (!location.hash.startsWith('#qr=')) return null;
  const m = /^#qr=([0-9a-f]{48})(?:&ir=([a-zA-Z0-9]+(?:\.[a-zA-Z0-9]+)?))?(?:&(?:fp|ts|id)=[a-z0-9.-]*)*$/.exec(location.hash);
  history.replaceState(null, '', location.pathname + location.search);
  return m ? { codigo: m[1], ir: m[2] || '' } : null;
}

/** Abre a aba de [ir] ("extras.cartaoCasa") e rola até o cartão, com um realce curto para o olho achar. */
function irPara(ir) {
  if (!ir) return;
  const [aba, cartao] = ir.split('.');
  const alvo = cartao && $(cartao);
  const pagina = alvo && alvo.closest('.painel-aba');
  mudarAba(pagina ? pagina.id.slice(3).charAt(0).toLowerCase() + pagina.id.slice(4) : aba);
  if (!alvo) return;
  // Um <details> como destino (14/12/2026, "Escolher canais bloqueados"): o QR promete a lista, então ela já abre.
  if (alvo.tagName === 'DETAILS') alvo.open = true;
  setTimeout(() => manterNaVista(alvo), 150);
}

/**
 * Rola até [alvo] e o segue enquanto a página se arma (Sala 03/12/2026, item 279). Os carregadores da página (Sistema:
 * saúde, backup, Drive; Avançado: roteador, AdGuard, Wi-Fi) enchem cartões ACIMA depois da primeira rolagem, e o cartão
 * ia parar 360 a 2200 px abaixo da tela. Por até [ms]: quando a posição do cartão no documento muda (cresceu algo acima),
 * rola de novo, sem animação; a animação da primeira rolagem não muda essa posição, então não é interrompida. Para
 * quando a pessoa mexe (roda, toque, clique, tecla), quando a página dele fecha ou quando outra ida começa. O realce
 * dura até 2,4 s depois do último ajuste.
 */
function manterNaVista(alvo, ms = 3000) {
  if (manterNaVista.parar) manterNaVista.parar();
  const pagina = alvo.closest('.painel-aba');
  const SINAIS = ['wheel', 'touchstart', 'pointerdown', 'keydown'];
  const fim = Date.now() + ms;
  let timer = 0, timerRealce = 0, parado = false;
  const noDocumento = () => alvo.getBoundingClientRect().top + window.scrollY;
  const realcar = () => {
    alvo.classList.add('realce');
    clearTimeout(timerRealce);
    timerRealce = setTimeout(() => alvo.classList.remove('realce'), 2400);
  };
  const parar = () => {
    if (parado) return;
    parado = true;
    clearTimeout(timer);
    for (const s of SINAIS) window.removeEventListener(s, parar, true);
    if (manterNaVista.parar === parar) manterNaVista.parar = null;
  };
  manterNaVista.parar = parar;
  for (const s of SINAIS) window.addEventListener(s, parar, true);
  // Com "reduzir movimento" a rolagem é instantânea (WCAG 2.3.3), igual à de navigation.js.
  alvo.scrollIntoView({ behavior: window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth', block: 'start' });
  realcar();
  let antes = noDocumento();
  const passo = () => {
    if (parado) return;
    if (pagina && pagina.hidden) { parar(); return; }
    const agora = noDocumento();
    if (Math.abs(agora - antes) > 1) {
      antes = agora;
      alvo.scrollIntoView({ block: 'start' });
      realcar();
    }
    if (Date.now() < fim) timer = setTimeout(passo, 100); else parar();
  };
  timer = setTimeout(passo, 100);
}

async function entrarPeloQr(qr) {
  try {
    await chamar('POST', '/api/entrar-qr', { codigo: qr.codigo });
    await abrirPainel();
    aviso('Entrou pelo QR da TV. Para instalar ou desinstalar, o painel ainda pede o PIN.', 'ok');
    irPara(qr.ir);
    return true;
  } catch (e) {
    // Código vencido ou já usado: cai na entrada normal (se já estiver logado, segue logado).
    aviso(textoErro(e), 'erro');
    return false;
  }
}

// O leitor de QR pode abrir o link numa aba que já está no painel: aí só o fragmento muda, sem recarregar a página.
window.addEventListener('hashchange', () => {
  const qr = pegarCodigoQr();
  if (qr) entrarPeloQr(qr);
  else if (!$('telaPainel').hidden && location.hash === '') mudarAba('inicio', false);
});

/**
 * Ideia 55: "Enviar para a TV" pelo compartilhar do celular (manifest.webmanifest, share_target). O Chrome abre
 * "/?titulo=…&texto=…&url=…"; com o painel aberto, confirma e manda para /api/compartilhar (vídeo do YouTube abre no
 * YouTube da TV, outro link abre na TV, texto vira recado). A barra de endereço é limpa para não reenviar ao recarregar.
 */
async function enviarCompartilhado() {
  const q = new URLSearchParams(location.search);
  const dados = { titulo: q.get('titulo') || '', texto: q.get('texto') || '', url: q.get('url') || '' };
  if (!dados.titulo && !dados.texto && !dados.url) return;
  history.replaceState(null, '', '/' + location.hash);
  const resumo = (dados.url || dados.texto || dados.titulo).slice(0, 160);
  const ok = await confirmar('Mandar para a TV?', resumo, 'Mandar', async () => {
    const r = await chamar('POST', '/api/compartilhar', dados);
    aviso(r.feito === 'recado' ? 'Recado na TV.' : (r.feito === 'youtube' ? 'Abrindo no YouTube da TV.' : 'Abrindo na TV.'), 'ok');
  }, false);
  return ok;
}

(async () => {
  await cadeado.decidido;   // com código no endereço: antes de gastá-lo, saber se a página troca para o https
  if (location.hash.startsWith('#primeira=')) return;   // ideia 97: o assistente da 1ª configuração (primeira.js) cuida
  // Elevação 18.1: link de convite (família ou visita). O código sai do endereço na hora (não fica no histórico).
  if (location.hash.startsWith('#convite=')) {
    const codigo = location.hash.slice('#convite='.length);
    history.replaceState(null, '', location.pathname);
    try { await chamar('POST', '/api/convite/entrar', { codigo }); await abrirPainel(); return; }
    catch (e) { mostrarEntrar(textoErro(e)); return; }
  }
  const qr = pegarCodigoQr();
  if (qr && await entrarPeloQr(qr)) return;
  try {
    const e = await chamar('GET', '/api/estado');
    if (e.logado) { await abrirPainel(); if (qr) irPara(qr.ir); } else mostrarEntrar();
  } catch (e) {
    mostrarEntrar();
  }
})();

// A IA do dono e o que a Sofy consertou sozinha (25/11/2026). A chave nunca volta da TV: só "tem uma guardada".
async function sofyIa() {
  const prov = $('sofyIaProvedor');
  if (!prov) return;
  const base = $('sofyIaBase'), modelo = $('sofyIaModelo'), chave = $('sofyIaChave'), estado = $('sofyIaEstado');
  const dizer = (t) => { estado.textContent = t; estado.hidden = !t; };
  const mostrar = () => { $('sofyIaLinhaBase').hidden = prov.value !== 'custom'; };
  if (!prov.dataset.ligada) {
    prov.dataset.ligada = '1';
    try {
      const d = await chamar('GET', '/api/sofy/ai'); prov.value = d.provider || ''; base.value = d.base || ''; modelo.value = d.model || '';
      $('sofyIaModeloRevisao').value = d.model_review || '';
      const b = d.backup || {};
      $('sofyIa2Provedor').value = b.provider || ''; $('sofyIa2Base').value = b.base || ''; $('sofyIa2Modelo').value = b.model || '';
      // Gasto do mês na chave do dono (em dólares: tokens da resposta da IA vezes o preço do modelo) e o teto que ele escolheu.
      const usd = (n) => 'US$ ' + (n || 0).toFixed(2);
      $('sofyIaTeto').value = String(d.budget_usd == null ? 20 : d.budget_usd);
      $('sofyIaUso').textContent = usd(d.month_usd) + ' / ' + (d.budget_usd ? usd(d.budget_usd) : '∞');
      $('sofyIaUsoLinha').hidden = !d.provider;
      // Aos 80% a Sofy usa só o modelo barato; aos 100% ela para até o dia 1.
      const modo = $('sofyIaModo');
      modo.textContent = d.mode === 'stopped' ? 'Teto do mês atingido: a Sofy parou de perguntar à IA até o dia 1.'
        : d.mode === 'cheap' ? 'Já gasto 80% do teto: a Sofy usa só o modelo barato até o dia 1.' : '';
      modo.hidden = !modo.textContent;
    } catch (e) { $('cartaoSofyIa').hidden = true; delete prov.dataset.ligada; return; }   // tenta de novo na próxima visita
    $('cartaoSofyIa').hidden = false;
    mostrar();
    prov.addEventListener('change', mostrar);
    // IA reserva: mesmo formulário, gravado com {backup:true}.
    const prov2 = $('sofyIa2Provedor'), estado2 = $('sofyIa2Estado');
    const dizer2 = (t) => { estado2.textContent = t; estado2.hidden = !t; };
    const mostrar2 = () => { $('sofyIa2LinhaBase').hidden = prov2.value !== 'custom'; };
    mostrar2();
    prov2.addEventListener('change', mostrar2);
    $('sofyIa2Salvar').addEventListener('click', async () => {
      const corpo = { backup: true, provider: prov2.value, base: $('sofyIa2Base').value, model: $('sofyIa2Modelo').value };
      if ($('sofyIa2Chave').value) corpo.key = $('sofyIa2Chave').value;
      try { await chamar('POST', '/api/sofy/ai', corpo); $('sofyIa2Chave').value = ''; dizer2('Salvo.'); } catch (e) { dizer2(textoErro(e)); }
    });
    $('sofyIa2Testar').addEventListener('click', async () => {
      dizer2('');
      try { const r = await chamar('POST', '/api/sofy/ai', { test: true, backup: true }); dizer2(r.ok ? 'A IA respondeu.' : 'A IA não respondeu. Confira a chave, o endereço e o modelo.'); }
      catch (e) { dizer2(textoErro(e)); }
    });
    $('sofyIaSalvar').addEventListener('click', async () => {
      const corpo = { provider: prov.value, base: base.value, model: modelo.value, model_review: $('sofyIaModeloRevisao').value };
      // Campo vazio = manter o teto de agora (não vale como "sem teto"; para isso, escreva 0).
      const campoTeto = $('sofyIaTeto'), teto = campoTeto.value.trim().replace(',', '.');
      // Texto que o campo numérico não entende chega vazio (badInput): é recusado, como o negativo, e nada é gravado.
      if (campoTeto.validity.badInput || (teto !== '' && !(Number.isFinite(Number(teto)) && Number(teto) >= 0))) {
        dizer('Teto inválido: use um número de 0 para cima (0 = sem teto).'); return;
      }
      if (teto !== '') corpo.budget_usd = Number(teto);
      if (chave.value) corpo.key = chave.value;
      try { await chamar('POST', '/api/sofy/ai', corpo); chave.value = ''; dizer('Salvo.'); } catch (e) { dizer(textoErro(e)); }
    });
    $('sofyIaTestar').addEventListener('click', async () => {
      dizer('');
      try { const r = await chamar('POST', '/api/sofy/ai', { test: true }); dizer(r.ok ? 'A IA respondeu.' : 'A IA não respondeu. Confira a chave, o endereço e o modelo.'); }
      catch (e) { dizer(textoErro(e)); }
    });
  }
  try {
    const casos = ((await chamar('GET', '/api/sofy/ai')).cases || []).filter((c) => (c.tried || []).length);
    const ul = $('listaSofyConsertos');
    ul.textContent = '';
    for (const c of casos.slice(-12).reverse()) {
      const li = document.createElement('li');
      const marca = c.state === 'FIXED' ? '✓' : c.state === 'GIVEN_UP' ? '!' : '…';
      li.textContent = marca + ' ' + c.subject + ' · ' + c.tried.map((t) => t.tool.toLowerCase()).join(' → ');
      li.translate = false;
      ul.appendChild(li);
    }
    $('sofyConsertos').hidden = !casos.length;
  } catch (e) { /* fica como está */ }
}

// Item 20: cartão "Use pelo app" só no Chrome do Android (não no WebView do próprio app, que tem "; wv)").
document.addEventListener('DOMContentLoaded', () => {
  const c = $('cartaoApp'); if (!c) return;
  const ua = navigator.userAgent || '';
  let dispensou = false;
  try { dispensou = localStorage.getItem('cartaoAppFora') === '1'; } catch (e) { /* sem armazenamento */ }
  if (!/Android/i.test(ua) || /; wv\)/.test(ua) || dispensou) return;
  c.hidden = false;
  $('dispensarApp').addEventListener('click', () => {
    c.hidden = true;
    try { localStorage.setItem('cartaoAppFora', '1'); } catch (e) { /* tanto faz */ }
  });
});

// Leitor de tela: controles com o mesmo nome (vários "Adicionar", "Revogar", "Nome"...) viram "Adicionar – Aniversários" etc.
// O contexto vem do próprio painel (título do cartão ou texto da linha), então não há texto novo para traduzir nas 26 línguas.
// Roda de novo quando a página muda (linhas criadas depois) e é idempotente: o nome original fica em data-nome-base.
function desambiguarNomes() {
  const texto = (el) => (el.textContent || '').replace(/\s+/g, ' ').trim();
  // Nome que veio do texto do botão: "Ligar" que virou "Desligar" perde o rótulo antigo e ganha outro abaixo.
  for (const el of document.querySelectorAll('[data-nome-texto]')) {
    if (el.dataset.nomeTexto === texto(el)) continue;
    el.removeAttribute('aria-label');
    delete el.dataset.nomeBase; delete el.dataset.nomeTexto;
  }
  const nomeBase = (el) => el.dataset.nomeBase
    || el.getAttribute('aria-label')
    || texto(el)
    || el.getAttribute('placeholder') || el.getAttribute('title') || '';
  const contexto = (el) => {
    const linha = el.closest('li, tr, .linha-registro');
    // O nome do item da linha (app, aparelho) diz mais que o começo do texto corrido dela.
    const titulo = linha && linha.querySelector('.nome, strong');
    const t = linha && ((titulo || linha).textContent || '').replace(/\s+/g, ' ').trim();
    if (t) return t.slice(0, 40);
    // Sem linha: o título mais próximo ANTES do controle (um cartão pode ter vários, ex.: "IA da Sofy" e "IA reserva").
    const cartao = el.closest('.cartao, section, fieldset') || document.body;
    let h = null;
    for (const c of cartao.querySelectorAll('h2, h3, h4, legend')) {
      if (c.compareDocumentPosition(el) & Node.DOCUMENT_POSITION_FOLLOWING) h = c; else break;
    }
    return h ? (h.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 40) : '';
  };
  const grupos = new Map();
  for (const el of document.querySelectorAll('button, input:not([type=hidden]), select, textarea')) {
    if (el.hasAttribute('aria-labelledby') || el.hasAttribute('aria-describedby')) continue;
    const n = nomeBase(el).toLowerCase();
    if (!n) continue;
    if (!grupos.has(n)) grupos.set(n, []);
    grupos.get(n).push(el);
  }
  for (const els of grupos.values()) {
    if (els.length < 2) continue;
    const ctxs = els.map(contexto);
    const distintos = new Set(ctxs).size === els.length;
    els.forEach((el, i) => {
      const base = nomeBase(el);
      // Mesmo contexto em todos (dois "Voltar" no mesmo cartão): só o número os separa.
      const ctx = distintos ? ctxs[i] : (ctxs[i] ? ctxs[i] + ' ' : '') + (i + 1);
      if (!ctx || ctx.toLowerCase() === base.toLowerCase()) return;
      if (!el.dataset.nomeBase && !el.hasAttribute('aria-label') && texto(el)) el.dataset.nomeTexto = texto(el);
      el.dataset.nomeBase = base;
      el.setAttribute('aria-label', base + ' – ' + ctx);
    });
  }
}
{
  let agendado = 0;
  const agendar = () => { clearTimeout(agendado); agendado = setTimeout(desambiguarNomes, 150); };
  document.addEventListener('DOMContentLoaded', () => {
    agendar();
    new MutationObserver(agendar).observe(document.body, { childList: true, subtree: true });
  });
}
