// Aba "Extras" do painel (ideias de 10/11/2026; rotas em PainelExtras.kt). Arquivo separado do app.js para não
// conflitar com os PRs abertos. Usa as funções globais do app.js: $, chamar, mostrar, confirmar, PrecisaPin.
// Todo texto vindo da TV entra por textContent (nunca innerHTML).
'use strict';

const NOMES_CHAVES = {
  JANELA_OTA: 'Atualização do sistema só de madrugada (3h às 5h)',
  TRAVAR_CRITICOS: 'Travar "Forçar parada" e "Limpar dados" do Sofaly e da VPN',
  PIN_HOME: 'Pedir o PIN para mudar a organização da HOME',
  FILTRO_NOTURNO: 'Filtro noturno (tela mais quente no horário abaixo)',
  COR_DO_FUNDO: 'Cor de destaque tirada do fundo (tema Galeria)',
  DIARIO_DNS: 'Diário de acessos por app (fica só na TV, 7 dias)',
  DEBLOAT_POS_OTA: 'Refazer a limpeza de apps depois de atualizar o sistema',
  HORA_DORMIR: 'Hora de dormir (só apps liberados e volume com teto)',
  TOCANDO_AGORA: 'Tocando agora (lê o que está tocando na TV)',
  MODO_LEVE: 'Modo leve (animações mais curtas)',
  SOM_NAVEGACAO: 'Clique ao navegar nas outras telas',
  RECADO_LINK: 'Recado por link (Home Assistant, TvOverlay)',
  VER_TELA: 'Ver a tela pelo Claude (a TV avisa)',
  SONO_SUAVE: 'Desligar suave (o timer escurece a tela e baixa o volume nos últimos 5 min)',
  MURAL: 'Mural da família no painel rápido',
  PRESENCA: 'Desligar quando todos saírem de casa (roteador UniFi)',
  HOJE_NA_TV: '"Hoje na TV" na tela Buscar',
  RETROSPECTIVA: 'Retrospectiva da semana (domingo à noite)',
  RETROSPECTIVA_ANO: 'Sua TV no ano (em dezembro, no protetor)',
  ENTRADAS_TV: 'Entradas HDMI em Aplicativos (só em TV com entrada)',
  NAO_PERTURBE: 'Não perturbe (avisos esperam durante filme, madrugada ou visita)',
  NAO_PERTURBE_FILME: 'Não perturbe durante filme: avisos comuns esperam e voltam num resumo (alarme, campainha e segurança sempre aparecem)',
  ABERTURA_PRONTA: 'Pular abertura (IntroDB: pergunta onde fica a abertura do episódio)',
  MODO_SIMPLES: 'Tela fácil (cartões grandes e nome falado)',
  TEMPO_TELA: 'Tempo de tela por dia (acabou, só os apps liberados abrem)',
  AGENDA_TODAS: 'Agenda de todas as contas Google da TV juntas',
  LER_FOCO: 'Ler em voz alta o que está em foco nas telas do Sofaly',
  CARD_JOGOS: 'Categoria Jogar na tela inicial (desligada, os jogos ficam em Aplicativos)',
  MODO_JOGO: 'Modo jogo: com um jogo aberto, protetor, filtro noturno e avisos esperam',
  CONTROLE_ABRE_JOGOS: 'Ligar um controle de videogame abre a tela Jogos',
  CARTAO_PLACAR: 'Próximo jogo do seu time no item TV da tela inicial',
  CARTAO_COTACAO: 'Cotação do dia ao lado do clima (Frankfurter, grátis)',
  CARTAO_CONTAGEM: 'Contagem regressiva no alto da tela inicial (últimos 7 dias)',
  CARTAO_LEMBRETE_CASA: 'Lembretes da casa no alto da tela inicial',
  CARTAO_SERVICO: 'Aviso quando um serviço seu sai do ar',
  CARTAO_LUA: 'Fase da lua na previsão do tempo',
  AVISO_CAMPAINHA: 'Aviso da campainha: mostra a câmera por cima do que estiver passando quando a campainha toca (precisa do Home Assistant)',
  AVISO_PESSOA: 'Aviso de pessoa desconhecida: mostra a câmera por cima do que estiver passando quando ela vê um estranho (precisa do Home Assistant)',
  AVISO_ALARME: 'Aviso do alarme da casa: mostra um aviso por cima do que estiver passando quando o alarme dispara (precisa do Home Assistant)',
};

const hhmm = (m) => String(Math.floor(m / 60)).padStart(2, '0') + ':' + String(m % 60).padStart(2, '0');
const minutos = (t) => { const [h, m] = (t || '0:0').split(':').map(Number); return h * 60 + m; };

/** Ação que pode pedir o PIN: o quadro do app.js pede o PIN e tenta de novo. */
const comPin = (titulo, texto, ok, fazer) => confirmar(titulo, texto, ok, fazer);

// ---------- aba ----------

// O mudarAba do app.js avisa com o evento "aba": aqui carrega a nossa, e para o vídeo ao sair dela.
document.addEventListener('aba', (ev) => {
  if (ev.detail === 'extras') carregarExtras(); else pararVideo();
  // Direto no /api/extras/tocando (que diz se a chave está ligada): o /api/extras/estado é só do dono, e família e
  // visita nunca viam o "Tocando agora" sozinho (caça 03/12/2026).
  if (ev.detail === 'controle') verTocando();
});

async function carregarExtras() {
  await Promise.all([carregarChavesExtras(), carregarCenas(), carregarLoja(), carregarTurma()]).catch((e) => mostrar($('statusExtras'), textoErro(e)));
}

// ---------- chaves ----------

/** Uma chave (liga/desliga) com o rótulo; muda na TV na hora, com o PIN quando a TV exige. */
function linhaChave(chave, ligado, e) {
  const rotulo = document.createElement('label');
  rotulo.className = 'linha-chave';
  rotulo.dataset.atalho = 'chave:' + chave;   // a estrela de "Seus atalhos" (shortcuts.js)
  const caixa = document.createElement('input');
  caixa.type = 'checkbox';
  caixa.setAttribute('role', 'switch');
  caixa.checked = ligado;
  const estado = document.createElement('span');
  estado.className = 'estado-chave';
  const pintar = () => { estado.textContent = caixa.checked ? 'Ligado' : 'Desligado'; estado.classList.toggle('ligado', caixa.checked); };
  pintar();
  const gravar = async () => {
    pintar();
    const mudar = () => chamar('POST', '/api/extras/chave', { chave, ligado: caixa.checked });
    try {
      const r = e.comPin.includes(chave)
        ? await comPin('Mudar chave', NOMES_CHAVES[chave] || chave, caixa.checked ? 'Ligar' : 'Desligar', mudar)
        : await mudar();
      if (!r) { caixa.checked = !caixa.checked; pintar(); return; }   // cancelou
      carregarChavesExtras(r);
      // Estudo do painel (PR 4): Desfazer na própria página. O mesmo caminho de volta (PIN se a chave pedir).
      if (typeof avisoDesfazer === 'function') avisoDesfazer(NOMES_CHAVES[chave] || chave, caixa.checked, () => { caixa.checked = !caixa.checked; return gravar(); });
      if (typeof desenharAtalhos === 'function' && !rotulo.closest('#listaAtalhos')) desenharAtalhos();
    } catch (err) { caixa.checked = !caixa.checked; pintar(); aviso(textoErro(err), 'erro'); }
  };
  caixa.addEventListener('change', gravar);
  const nome = document.createElement('span');
  nome.className = 'nome-chave';
  nome.textContent = (NOMES_CHAVES[chave] || chave) + (e.comPin.includes(chave) ? ' (PIN)' : '');
  // Janela de atualização e diário de DNS só agem com o Device Owner (caça 03/12/2026): sem ele, diz embaixo do nome.
  if (e.dono === false && (e.soComDono || []).includes(chave)) {
    const dica = document.createElement('small');
    dica.className = 'dica-chave';
    dica.textContent = 'Só funciona com o Sofaly como dono da TV';
    nome.append(dica);
  }
  rotulo.append(nome, estado, caixa);
  return rotulo;
}

/**
 * Painel v3 (16/11/2026): cada chave aparece na página do mesmo assunto em que a TV a mostra (ExtrasAbas.kt, que o
 * servidor manda em "abas"): um cartão "Ligar e desligar" com data-chaves="APARENCIA" etc. As que não têm página
 * (sistema, rede, ou chave nova que a TV ainda não pôs em nenhuma aba) ficam em Avançado › Outros recursos.
 * Nome próprio (03/12/2026): chamava carregarChaves, o mesmo da digital em chave.js, e a de chave.js (carregada depois)
 * tomava o lugar: as chaves sumiam e o filtro noturno salvava 00:00-00:00. PanelScriptNamesTest recusa nome repetido.
 */
async function carregarChavesExtras(dados, gravou = '') {   // [gravou]: 'filtro', 'noite' ou 'dormir', o cartão que acabou de ser salvo
  const vale = novoPedido('chavesExtras');   // a resposta de ligar uma chave também passa por aqui: a leitura velha não volta por cima
  const e = dados || await chamar('GET', '/api/extras/estado');
  if (!vale()) return;
  const abas = e.abas || {};
  const lugar = {};
  for (const c of document.querySelectorAll('.chaves-pagina[data-chaves]')) {
    for (const a of c.dataset.chaves.split(' ')) lugar[a] = c;
    c.querySelector('.lista-chaves').replaceChildren();
    c.hidden = true;
  }
  const lista = $('chavesExtras');
  lista.replaceChildren();
  for (const [chave, ligado] of Object.entries(e.chaves)) {
    const cartao = lugar[abas[chave]];
    if (cartao) { cartao.querySelector('.lista-chaves').append(linhaChave(chave, ligado, e)); cartao.hidden = false; }
    else lista.append(linhaChave(chave, ligado, e));
  }
  // Esta resposta também é a de ligar uma chave: o que está digitado nos outros cartões e ainda não foi salvo fica.
  if (e.noite) { campoDaTv($('noiteInicio'), hhmm(e.noite.inicio), gravou === 'noite'); campoDaTv($('noiteFim'), hhmm(e.noite.fim), gravou === 'noite'); }
  campoDaTv($('filtroInicio'), hhmm(e.filtro.inicio), gravou === 'filtro');
  campoDaTv($('filtroFim'), hhmm(e.filtro.fim), gravou === 'filtro');
  campoDaTv($('filtroForca'), String(e.filtro.forca), gravou === 'filtro');
  campoDaTv($('macWol'), e.mac || '');
  campoDaTv($('ipWol'), e.pcIp || '');
  mostrar($('otaExtras'), e.otaPendente ? 'Há uma atualização do sistema esperando a janela das 3h.' : '');
  if (e.diarioErro) mostrar($('statusExtras'), 'Diário de acessos: ' + e.diarioErro);
  // 2ª leva (10/11/2026)
  const dormiu = gravou === 'dormir';
  campoDaTv($('dormirInicio'), hhmm(e.dormir.inicio), dormiu);
  campoDaTv($('dormirFim'), hhmm(e.dormir.fim), dormiu);
  campoDaTv($('dormirTeto'), String(e.dormir.teto), dormiu);
  campoDaTv($('dormirApps'), e.dormir.apps, dormiu);
  desenharDias(e.dormir.dias || [], dormiu);
  mostrar($('livreExtras'), 'Espaço livre na TV: ' + e.livre);
  if (e.chaves.TOCANDO_AGORA) verTocando();
}

$('btnFiltroExtras').addEventListener('click', async () => {
  if (!$('filtroInicio').value || !$('filtroFim').value) return;   // como na noite da casa: vazio não vira 00:00
  try {
    await carregarChavesExtras(await chamar('POST', '/api/extras/filtro', {
      inicio: minutos($('filtroInicio').value), fim: minutos($('filtroFim').value), forca: Number($('filtroForca').value),
    }), 'filtro');
    mostrar($('statusFiltro'), 'Filtro salvo.');   // no cartão do filtro (Tela e energia); #statusExtras fica em Avançado
  } catch (e) { mostrar($('statusFiltro'), textoErro(e)); }
});

// Noite da casa (caça 03/12/2026): o horário que o Não perturbe e o filtro seguem. A resposta traz o filtro de novo
// (quem segue a noite muda junto).
$('btnNoiteCasa').addEventListener('click', async () => {
  if (!$('noiteInicio').value || !$('noiteFim').value) return;   // campos ainda vazios (estado não chegou): não grava 00:00
  try {
    await carregarChavesExtras(await chamar('POST', '/api/extras/noite', { inicio: minutos($('noiteInicio').value), fim: minutos($('noiteFim').value) }), 'noite');
    mostrar($('statusNoiteCasa'), 'Noite da casa salva.');
  } catch (e) { mostrar($('statusNoiteCasa'), textoErro(e)); }
});

// ---------- tela ao vivo (H.264 cru em quadros [4 bytes de tamanho][NAL], ver VideoAoVivo.kt) ----------
// Quadro de tamanho 0 = a tela da TV parou de mudar e não vem mais nada por agora.

let video = null;   // { alvo, jmuxer, abortar }: existe desde o toque, para dar para parar enquanto a TV ainda não respondeu

// Onde o vídeo aparece: na aba Extras ou na aba Controle (no lugar da foto). Só um de cada vez (a TV só grava um).
const ALVO_EXTRAS = { node: 'videoExtras', status: 'statusVideoExtras', parar: 'btnPararVideoExtras' };

async function verAoVivo(alvo = ALVO_EXTRAS) {
  soltarVideo();
  mostrar($(alvo.status), 'Ligando o vídeo na TV...');
  // O JMuxer só cria o vídeo se o navegador já abriu o MediaSource quando o primeiro quadro chega. Se o quadro ganhava essa
  // corrida, o vídeo ficava preto até o fim, mesmo com a tela mudando: por isso nada é lido antes de ele dizer que abriu.
  let abriu;
  const aberto = new Promise((certo) => { abriu = certo; });
  const jmuxer = new JMuxer({ node: alvo.node, mode: 'video', flushingTime: 0, fps: 30, debug: false, onReady: abriu });
  const abortar = new AbortController();
  const meu = video = { alvo, jmuxer, abortar };
  // Fim deste vídeo. Se a pessoa já parou, saiu da página ou abriu outro, quem fez isso já arrumou a tela.
  const acabou = (texto) => {
    if (video !== meu) return false;
    pararVideo();
    // No Controle a linha de estado volta a ser da foto em um segundo e apagava o motivo antes de dar para ler.
    if (alvo.fim && texto) aviso(texto); else mostrar($(alvo.status), texto);
    return true;
  };
  let resp;
  try {
    resp = await fetch('/api/extras/video', { credentials: 'same-origin', cache: 'no-store', signal: abortar.signal });
  } catch (e) { acabou('Não consegui falar com a TV.'); return; }
  if (resp.status === 401) { if (acabou('')) mostrarEntrar('Sessão expirada: entre de novo.'); return; }
  if (!resp.ok) { acabou(`A TV recusou (${resp.status}).`); return; }
  await aberto;
  if (video !== meu) return;
  const leitor = resp.body.getReader();
  $(alvo.parar).hidden = false;
  mostrar($(alvo.status), '');
  let pendente = new Uint8Array(0);
  let chegou = false;
  let preso = false;   // entrou algo no JMuxer depois da última vez que ele mostrou tudo
  // O JMuxer só monta um quadro quando vê o começo do seguinte. Com a tela parada não há seguinte, e o vídeo ficava preto
  // (ou um passo atrás do que a TV mostrava). Duas marcas de fim de quadro (NAL 9, sem imagem) fazem o papel dele: a primeira
  // fecha a última NAL, a segunda fecha o quadro.
  const mostrarTudo = () => {
    if (!preso) return;
    preso = false;
    for (let i = 0; i < 2; i++) jmuxer.feed({ video: new Uint8Array([0, 0, 0, 1, 9, 0xf0]) });
    entregar();
  };
  // O navegador recusa um pedaço enquanto ainda engole o anterior, e o JMuxer só tentaria de novo no próximo quadro. No fim,
  // pula para o último quadro: num aparelho ocupado o navegador o descartava por atraso e deixava o anterior na tela.
  const entregar = () => {
    const b = video === meu && jmuxer.bufferControllers;
    if (!b) return;
    jmuxer.releaseBuffer();
    if (b.video.queue.length || b.video.sourceBuffer.updating) { setTimeout(entregar, 30); return; }
    const tela = $(alvo.node);
    if (tela.buffered.length) tela.currentTime = tela.buffered.end(tela.buffered.length - 1) - 0.001;
  };
  try {
    for (;;) {
      const { value, done } = await leitor.read();
      if (done || video !== meu) break;
      const junto = new Uint8Array(pendente.length + value.length);
      junto.set(pendente); junto.set(value, pendente.length);
      let i = 0;
      while (junto.length - i >= 4) {
        const n = ((junto[i] << 24) >>> 0) + (junto[i + 1] << 16) + (junto[i + 2] << 8) + junto[i + 3];
        if (junto.length - i - 4 < n) break;
        if (n) { jmuxer.feed({ video: junto.subarray(i + 4, i + 4 + n) }); chegou = preso = true; } else mostrarTudo();
        i += 4 + n;
      }
      pendente = junto.slice(i);
    }
  } catch (e) { /* conexão fechada: fim */ }
  acabou(chegou ? 'O vídeo terminou (2 min). Clique em "Ver ao vivo" para continuar.'
    : 'Não chegou vídeo: o acesso avançado do Sofaly pode estar desligado, ou outra pessoa já está vendo.');
}

/** Larga o vídeo atual (a TV para de gravar quando a conexão cai) sem mexer no resto da tela. */
function soltarVideo() {
  const v = video;
  if (!v) return null;
  video = null;
  v.abortar.abort();
  try { v.jmuxer.destroy(); } catch (e) {}
  $(v.alvo.parar).hidden = true;
  mostrar($(v.alvo.status), '');
  return v;
}

function pararVideo() {
  const v = soltarVideo();
  if (v && v.alvo.fim) v.alvo.fim();
}

if ($('btnVideoExtras')) $('btnVideoExtras').addEventListener('click', () => verAoVivo());   // o cartão "Tela ao vivo" juntou-se ao Controle (painel v3)
if ($('btnPararVideoExtras')) $('btnPararVideoExtras').addEventListener('click', pararVideo);

// ---------- recado com foto (a página reduz a foto antes de mandar) ----------

async function reduzir(arquivo, lado = 960) {
  const bmp = await createImageBitmap(arquivo);   // sem <img>: a CSP do painel não deixa abrir imagem de blob:
  const k = Math.min(1, lado / Math.max(bmp.width, bmp.height));
  const c = document.createElement('canvas');
  c.width = Math.round(bmp.width * k); c.height = Math.round(bmp.height * k);
  c.getContext('2d').drawImage(bmp, 0, 0, c.width, c.height);
  return c.toDataURL('image/jpeg', 0.82).split(',')[1];
}

$('formFotoExtras').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const f = $('fotoExtras').files[0];
  if (!f) { mostrar($('statusFotoExtras'), 'Escolha uma foto.'); return; }
  try {
    mostrar($('statusFotoExtras'), 'Mandando...');
    await chamar('POST', '/api/extras/recado-foto', { imagem: await reduzir(f), texto: $('textoFotoExtras').value });
    mostrar($('statusFotoExtras'), 'Na tela da TV.');
  } catch (e) { mostrar($('statusFotoExtras'), textoErro(e)); }
});

// ---------- cenas ----------
// Cena montada por lista (14/11/2026, ideia 3): cada ação é uma linha com menus que mudam conforme o tipo. O JSON
// continua por baixo (o mesmo {"acoes":[...]} do catálogo ComandosIa) e aparece em "Ver como JSON" para quem quiser.

const MAX_ACOES_CENA = 5;
const SIM_NAO = [['true', 'Ligar'], ['false', 'Desligar']];
// Um campo: {k, op: [[valor, rótulo]...]} = menu; {k, num: [min, max], padrao, sufixo} = número; {k, txt, max, dica} = texto;
// {k: 'pacote', app: true} = apps da TV; {k: 'entidade', casa: true} = aparelhos do Home Assistant; {hora: true} = despertador.
const TIPOS_CENA = [
  { tipo: 'abrir_app', nome: 'Abrir app', campos: [{ k: 'pacote', app: true }] },
  { tipo: 'abrir_tela', nome: 'Abrir tela', campos: [{ k: 'tela', op: [['previsao', 'Previsão do tempo'], ['agenda', 'Agenda'],
    ['despertador', 'Despertador'], ['configuracoes', 'Configurações'], ['inicio', 'Tela inicial']] }] },
  { tipo: 'volume', nome: 'Volume', campos: [{ k: 'acao', op: [['subir', 'Aumentar'], ['descer', 'Diminuir'], ['mudo', 'Mudo']] },
    { k: 'vezes', num: [1, 10], padrao: 3, sufixo: 'passos' }] },
  { tipo: 'midia', nome: 'Mídia', campos: [{ k: 'acao', op: [['pausar', 'Pausar'], ['tocar', 'Continuar'], ['proxima', 'Próximo'], ['anterior', 'Anterior']] }] },
  { tipo: 'modo_visita', nome: 'Modo visita', campos: [{ k: 'ligado', op: SIM_NAO, bool: true }] },
  { tipo: 'tocar_canal', nome: 'Canal da TV', campos: [{ k: 'canal', txt: true, max: 40, dica: 'Nome ou número (ex.: Globo)' }] },
  { tipo: 'casa', nome: 'Aparelho da casa', campos: [{ k: 'entidade', casa: true },
    { k: 'acao', op: [['ligar', 'Ligar'], ['desligar', 'Desligar'], ['alternar', 'Alternar']] }] },
  { tipo: 'recado', nome: 'Recado na tela', campos: [{ k: 'texto', txt: true, max: 200, dica: 'Mensagem' },
    { k: 'segundos', op: [['60', '1 min na tela'], ['30', '30 s na tela'], ['300', '5 min na tela']], numero: true }] },
  { tipo: 'timer', nome: 'Timer', campos: [{ k: 'minutos', num: [1, 240], padrao: 10, sufixo: 'min' }] },
  { tipo: 'desligar_em', nome: 'Desligar a TV em', campos: [{ k: 'minutos', num: [0, 480], padrao: 30, sufixo: 'min (0 cancela)' }] },
  // Botão de outro app (24/11/2026, extensões): só os botões que o dono já ligou em Plugins (tv.sofaly.plugin.TILE).
  { tipo: 'plugin_button', nome: 'Botão de outro app', campos: [{ k: 'pacote', plugin: true }] },
  { tipo: 'filtro_noturno', nome: 'Filtro noturno', campos: [{ k: 'ligado', op: SIM_NAO, bool: true }] },
  { tipo: 'mural', nome: 'Mural da família', campos: [{ k: 'lista', op: [['compras', 'Lista de compras'], ['recados', 'Recado fixo']] },
    { k: 'texto', txt: true, max: 60, dica: 'Item (ex.: leite)' }] },
  { tipo: 'tocar_titulo', nome: 'Tocar filme ou série', campos: [{ k: 'titulo', txt: true, max: 80, dica: 'Nome do filme ou da série' }] },
  { tipo: 'continuar', nome: 'Continuar o que estava vendo', campos: [] },
  { tipo: 'proximo_episodio', nome: 'Próximo episódio', campos: [{ k: 'titulo', txt: true, max: 80, dica: 'Série (vazio = a última vista)', opcional: true }] },
  { tipo: 'despertador', nome: 'Despertador', campos: [{ hora: true },
    { k: 'dias', op: [['', 'Uma vez'], ['0,1,2,3,4,5,6', 'Todo dia'], ['1,2,3,4,5', 'Seg a sex'], ['0,6', 'Fim de semana']], dias: true }] },
];
const TIPO_POR_NOME = Object.fromEntries(TIPOS_CENA.map((t) => [t.tipo, t]));

let acoesCena = [];   // [{tipo, ...campos}] no formato do catálogo
let appsCena = null;  // [[pacote, nome]]
let casaCena = null;  // [[id, nome]]
let botoesCena = null; // [[pacote, nome]] dos botões de outros apps já ligados

async function listaApps() {
  if (!appsCena) {
    const r = await chamar('GET', '/api/apps');
    appsCena = r.apps.map((a) => [a.pacote, a.nome]).sort((a, b) => a[1].localeCompare(b[1], localPainel()));
  }
  return appsCena;
}
async function listaBotoes() {
  if (!botoesCena || !botoesCena.length) {   // vazia: pode ter sido ligado um botão depois
    const r = await chamar('GET', '/api/plugins');
    botoesCena = (r.botoes || []).filter((b) => b.ligado).map((b) => [b.pacote, b.nome]);
  }
  return botoesCena;
}
async function listaCasa() {
  if (!casaCena || !casaCena.length) {   // vazia: a casa pode ter sido configurada depois
    const r = await chamar('GET', '/api/extras/casa');
    casaCena = (r.aparelhos || []).map((a) => [a.id, a.nome]);
  }
  return casaCena;
}

/** Ação nova com os valores padrão de cada campo (o primeiro do menu, o padrão do número). */
function acaoPadrao(tipo) {
  const a = { tipo };
  for (const c of TIPO_POR_NOME[tipo].campos) {
    if (c.hora) { a.hora = 7; a.minuto = 0; } else if (c.dias) { /* uma vez: sem dias */ } else if (c.op) a[c.k] = valorDe(c, c.op[0][0]);
    else if (c.num) a[c.k] = c.padrao;
  }
  return a;
}
const valorDe = (c, v) => c.bool ? v === 'true' : c.numero ? Number(v) : v;

function menu(rotulo, opcoes, atual, mudou) {
  const s = document.createElement('select'); s.setAttribute('aria-label', rotulo);
  for (const [v, t] of opcoes) { const o = document.createElement('option'); o.value = v; o.textContent = t; s.append(o); }
  s.value = atual; s.addEventListener('change', () => mudou(s.value));
  return s;
}

/** Os campos de uma linha. Apps e aparelhos da casa vêm das listas da TV (carregadas na 1ª vez). */
function camposDe(a, i) {
  const caixa = document.createElement('div'); caixa.className = 'cena-campos';
  const t = TIPO_POR_NOME[a.tipo];
  caixa.append(menu('Tipo da ação', TIPOS_CENA.map((x) => [x.tipo, x.nome]), a.tipo, (v) => { acoesCena[i] = acaoPadrao(v); desenharCena(); }));
  for (const c of t.campos) {
    if (c.hora) {
      const h = document.createElement('input'); h.type = 'time'; h.setAttribute('aria-label', 'Hora');
      h.value = String(a.hora).padStart(2, '0') + ':' + String(a.minuto).padStart(2, '0');
      h.addEventListener('change', () => { const m = minutos(h.value); a.hora = Math.floor(m / 60); a.minuto = m % 60; atualizarCena(); });
      caixa.append(h);
    } else if (c.dias) {
      caixa.append(menu('Dias', c.op, (a.dias || []).join(','), (v) => { if (v) a.dias = v.split(',').map(Number); else delete a.dias; atualizarCena(); }));
    } else if (c.op) {
      caixa.append(menu(c.k, c.op, String(a[c.k]), (v) => { a[c.k] = valorDe(c, v); atualizarCena(); }));
    } else if (c.num) {
      const n = document.createElement('input'); n.type = 'number'; n.min = c.num[0]; n.max = c.num[1]; n.value = a[c.k];
      n.setAttribute('aria-label', c.sufixo); n.title = c.sufixo; n.placeholder = c.sufixo;
      n.addEventListener('input', () => { a[c.k] = Math.round(Number(n.value)); atualizarCena(); });
      const rot = document.createElement('label'); rot.className = 'cena-numero';
      const suf = document.createElement('span'); suf.textContent = c.sufixo;
      rot.append(n, suf); caixa.append(rot);
    } else if (c.txt) {
      const x = document.createElement('input'); x.type = 'text'; x.maxLength = c.max; x.placeholder = c.dica; x.value = a[c.k] || '';
      x.setAttribute('aria-label', c.dica);
      x.addEventListener('input', () => { if (x.value.trim() || !c.opcional) a[c.k] = x.value; else delete a[c.k]; atualizarCena(); });
      caixa.append(x);
    } else if (c.app || c.casa || c.plugin) {
      const s = menu(c.app ? 'App' : c.plugin ? 'Botão de outro app' : 'Aparelho', [[a[c.k] || '', 'Carregando…']], a[c.k] || '', (v) => { a[c.k] = v; atualizarCena(); });
      caixa.append(s);
      (c.app ? listaApps() : c.plugin ? listaBotoes() : listaCasa()).then((l) => {
        if (!l.length && !a[c.k]) { s.options[0].textContent = c.casa ? 'Casa não configurada' : c.plugin ? 'Nenhum botão ligado' : 'Nenhum app'; return; }
        // O que a cena já usa e não está mais na lista (app removido, aparelho fora do ar) continua no menu: trocar pelo
        // primeiro da lista fazia "Salvar" gravar outra coisa sem a pessoa pedir.
        const itens = a[c.k] && !l.some(([v]) => v === a[c.k]) ? [[a[c.k], a[c.k]], ...l] : l;
        s.replaceChildren(...itens.map(([v, t]) => { const o = document.createElement('option'); o.value = v; o.textContent = t; return o; }));
        if (!a[c.k]) a[c.k] = l[0][0];
        s.value = a[c.k]; atualizarCena();
      }).catch((e) => { s.options[0].textContent = 'Não consegui listar'; mostrar($('statusCena'), textoErro(e)); });
    }
  }
  return caixa;
}

function botaoPequeno(texto, rotulo, classe, fazer) {
  const b = document.createElement('button'); b.type = 'button'; b.className = classe + ' botao-pequeno';
  b.textContent = texto; b.setAttribute('aria-label', rotulo); b.addEventListener('click', fazer);
  return b;
}

function desenharCena() {
  const lista = $('acoesLista');
  lista.replaceChildren(...acoesCena.map((a, i) => {
    const linha = document.createElement('div'); linha.className = 'cena-acao';
    const num = document.createElement('span'); num.className = 'cena-num'; num.textContent = String(i + 1);
    const mover = document.createElement('div'); mover.className = 'cena-mover';
    const trocar = (j) => { [acoesCena[i], acoesCena[j]] = [acoesCena[j], acoesCena[i]]; desenharCena(); };
    const subir = botaoPequeno('↑', 'Subir', 'botao-secundario', () => trocar(i - 1)); subir.disabled = i === 0;
    const descer = botaoPequeno('↓', 'Descer', 'botao-secundario', () => trocar(i + 1)); descer.disabled = i === acoesCena.length - 1;
    mover.append(subir, descer, botaoPequeno('✕', 'Tirar', 'botao-perigo', () => { acoesCena.splice(i, 1); desenharCena(); }));
    linha.append(num, camposDe(a, i), mover);
    return linha;
  }));
  atualizarCena();
}

/** Resumo legível de uma ação ("Volume: Aumentar, 3 passos"). */
function resumoAcao(a) {
  const t = TIPO_POR_NOME[a.tipo];
  if (!t) return a.tipo;
  const partes = t.campos.map((c) => {
    if (c.hora) return String(a.hora).padStart(2, '0') + ':' + String(a.minuto).padStart(2, '0');
    if (c.dias) return (c.op.find(([v]) => v === (a.dias || []).join(',')) || ['', ''])[1];
    if (c.app) return ((appsCena || []).find(([v]) => v === a[c.k]) || [])[1] || a[c.k];
    if (c.casa) return ((casaCena || []).find(([v]) => v === a[c.k]) || [])[1] || a[c.k];
    if (c.plugin) return ((botoesCena || []).find(([v]) => v === a[c.k]) || [])[1] || a[c.k];
    if (c.op) return (c.op.find(([v]) => v === String(a[c.k])) || ['', a[c.k]])[1];
    if (c.num) return a[c.k] == null ? '' : a[c.k] + ' ' + c.sufixo.split(' ')[0];   // a TV grava "mudo" sem passos
    return a[c.k] ? `"${a[c.k]}"` : '';
  }).filter(Boolean);
  return t.nome + (partes.length ? ': ' + partes.join(', ') : '');
}

function atualizarCena() {
  $('acoesCena').value = acoesCena.length ? JSON.stringify({ acoes: acoesCena }, null, 1) : '';
  $('btnAddAcao').disabled = acoesCena.length >= MAX_ACOES_CENA;
  $('contaAcoes').textContent = acoesCena.length >= MAX_ACOES_CENA ? 'máximo de 5 ações' : `até ${MAX_ACOES_CENA} ações`;
  $('resumoCena').hidden = !acoesCena.length;
  $('resumoCenaTexto').textContent = acoesCena.map(resumoAcao).join(' · ');
}

/** Quem edita o JSON à mão: se for válido, a lista segue o JSON (tipos que a lista não conhece ficam só no JSON). */
$('acoesCena').addEventListener('change', () => {
  try {
    const o = JSON.parse($('acoesCena').value || '{"acoes":[]}');
    const l = Array.isArray(o) ? o : o.acoes;
    if (!Array.isArray(l) || l.some((a) => !a || !TIPO_POR_NOME[a.tipo])) throw new Error();
    acoesCena = l.slice(0, MAX_ACOES_CENA); desenharCena(); mostrar($('statusCena'), '');
  } catch (e) { mostrar($('statusCena'), 'JSON inválido ou com tipo que a lista não conhece: {"acoes":[...]}.'); }
});

$('btnAddAcao').addEventListener('click', () => {
  if (acoesCena.length >= MAX_ACOES_CENA) return;
  acoesCena.push(acaoPadrao('abrir_app'));
  desenharCena();
});

// Eventos como gatilho (ideia 7): evento → cena. Os nomes batem com Gatilhos.Evento no Kotlin.
const EVENTOS_CENA = [
  ['midia_tocou', 'Filme ou vídeo começou'], ['midia_pausou', 'Filme ou vídeo pausou ou acabou'],
  ['tv_ligou', 'A TV ligou'], ['todos_sairam', 'Todos saíram (presença)'], ['chuva', 'Chuva chegando'],
  ['filme_acabou', 'Quando um filme acabar'],
  ['programa_comecou', 'Quando começar um programa marcado no guia'],
  ['nascer_do_sol', 'No nascer do sol'],
  ['por_do_sol', 'No pôr do sol'],
  ['campainha', 'Quando a campainha tocar'],
  ['alguem_chegou', 'Quando alguém chegar em casa'],
  ['internet_caiu', 'Quando a internet cair'],
  ['internet_voltou', 'Quando a internet voltar'],
  ['recado_chegou', 'Quando chegar um recado'],
  ['aniversario', 'No aniversário de alguém (9h)'],
  ['compromisso', 'Quando começar um compromisso da agenda'],
];

// "Só se" (mesmo dado da tela Automações da TV): condições que precisam valer juntas para o evento rodar a cena.
const CONDICOES_SO_SE = [['em_casa', 'Alguém em casa'], ['noite', 'Depois do pôr do sol'], ['dia_util', 'Dia útil']];

function desenharGatilhos(gatilhos, cenas, soSe, perfis) {
  const lista = $('gatilhosLista');
  lista.replaceChildren();
  for (const [chave, rotulo] of EVENTOS_CENA) {
    const bloco = document.createElement('div'); bloco.className = 'cena-evento';
    const linha = document.createElement('label'); linha.className = 'cena-linha';
    const texto = document.createElement('span'); texto.textContent = rotulo;
    const sel = document.createElement('select'); sel.dataset.evento = chave; sel.setAttribute('aria-label', rotulo);
    for (const nome of ['', ...cenas.map(c => c.nome)]) {
      const o = document.createElement('option'); o.value = nome; o.textContent = nome || 'nada'; sel.append(o);
    }
    sel.value = gatilhos[chave] || '';
    linha.append(texto, sel);
    // A linha "só se" só aparece com cena escolhida, como na TV (menos coisa na tela: Hick).
    const ss = document.createElement('fieldset'); ss.className = 'so-se'; ss.dataset.evento = chave;
    const lg = document.createElement('legend'); lg.textContent = 'Só se'; ss.append(lg);
    const marcadas = soSe[chave] || [];
    for (const [k, rot] of CONDICOES_SO_SE) {
      const l = document.createElement('label'); l.className = 'so-se-op';
      const c = document.createElement('input'); c.type = 'checkbox'; c.value = k; c.checked = marcadas.includes(k);
      const t = document.createElement('span'); t.textContent = rot; l.append(c, t); ss.append(l);
    }
    const lp = document.createElement('label'); lp.className = 'so-se-op so-se-perfil';
    const tp = document.createElement('span'); tp.textContent = 'Perfil';
    const sp = document.createElement('select'); sp.className = 'so-se-perfil-sel'; sp.setAttribute('aria-label', 'Perfil');
    const o0 = document.createElement('option'); o0.value = ''; o0.textContent = 'Qualquer perfil'; sp.append(o0);
    const atual = marcadas.find(x => x.startsWith('perfil:')) || '';
    const contas = (perfis || []).map(p => ['perfil:' + p.conta, p.nome]);
    // Perfil gravado que não está mais na lista continua na roda: salvar não o apaga sem querer.
    if (atual && !contas.some(c => c[0] === atual)) contas.unshift([atual, atual.slice(7).split('@')[0]]);
    for (const [v, n] of contas) { const o = document.createElement('option'); o.value = v; o.textContent = n; sp.append(o); }
    sp.value = atual;
    lp.append(tp, sp); ss.append(lp);
    const dica = document.createElement('p'); dica.className = 'aviso-curto'; dica.textContent = 'Todas as marcadas valem juntas. Sem nenhuma, roda sempre.'; ss.append(dica);
    ss.hidden = !sel.value;
    sel.addEventListener('change', () => { ss.hidden = !sel.value; });
    bloco.append(linha, ss);
    lista.append(bloco);
  }
}

/** O que está escolhido na tela: { corpo: evento -> cena, soSe: evento -> condições }. */
function lerGatilhos() {
  const corpo = {};
  const soSe = {};
  for (const sel of $('gatilhosLista').querySelectorAll('select[data-evento]')) if (sel.value) corpo[sel.dataset.evento] = sel.value;
  for (const ss of $('gatilhosLista').querySelectorAll('fieldset.so-se')) {
    if (!corpo[ss.dataset.evento]) continue;   // sem cena não há o que condicionar
    const l = [...ss.querySelectorAll('input:checked')].map(c => c.value);
    const p = ss.querySelector('.so-se-perfil-sel').value;
    if (p) l.push(p);
    if (l.length) soSe[ss.dataset.evento] = l;
  }
  return { corpo, soSe };
}

/** Criar ou apagar uma cena lê tudo de novo: as escolhas de evento que ainda não foram salvas continuam na tela. */
let gatilhosDaTv = null;
function atualizarGatilhos(r) {
  const antes = lerGatilhos();
  const mudou = gatilhosDaTv !== null && JSON.stringify(antes) !== gatilhosDaTv;
  desenharGatilhos(r.gatilhos || {}, r.cenas, r.so_se || {}, r.perfis || []);
  gatilhosDaTv = JSON.stringify(lerGatilhos());
  if (mudou) desenharGatilhos(antes.corpo, r.cenas, antes.soSe, r.perfis || []);
}

$('btnGatilhos').addEventListener('click', async () => {
  const { corpo, soSe } = lerGatilhos();
  try {
    if (await comPin('Eventos', 'Salvar os eventos que rodam cenas?', 'Salvar', async () => {
      await chamar('POST', '/api/extras/cenas/gatilhos', corpo);
      return chamar('POST', '/api/extras/cenas/so-se', soSe);
    })) { gatilhosDaTv = JSON.stringify({ corpo, soSe }); mostrar($('statusGatilhos'), 'Salvo.'); }
  } catch (e) { mostrar($('statusGatilhos'), textoErro(e)); }
});

async function carregarCenas() {
  const vale = novoPedido('cenas');
  const r = await chamar('GET', '/api/extras/cenas');
  if (!vale()) return;
  atualizarGatilhos(r);
  const lista = $('listaCenas');
  lista.replaceChildren();
  if (!r.cenas.length) { const p = document.createElement('p'); p.className = 'aviso'; p.textContent = 'Nenhuma cena ainda.'; lista.append(p); }
  for (const c of r.cenas) {
    const linha = document.createElement('div'); linha.className = 'linha-registro';
    const nome = document.createElement('strong'); nome.textContent = c.nome;
    const editar = document.createElement('button'); editar.type = 'button'; editar.className = 'botao-secundario'; editar.textContent = 'Editar';
    editar.addEventListener('click', () => {
      let l;
      try { const o = JSON.parse(c.acoes); l = (Array.isArray(o) ? o : o.acoes || []).slice(0, MAX_ACOES_CENA); } catch (e) { l = []; }
      // Cena criada pelo Claude pode ter um tipo que esta lista não monta: diz, em vez de o botão não fazer nada.
      if (l.some((a) => !a || !TIPO_POR_NOME[a.tipo])) { mostrar($('statusCena'), 'JSON inválido ou com tipo que a lista não conhece: {"acoes":[...]}.'); return; }
      acoesCena = l;
      $('nomeCena').value = c.nome; desenharCena();
      mostrar($('statusCena'), 'Salvar com o mesmo nome substitui a cena e gera um link novo (o antigo para de funcionar).');
      $('nomeCena').scrollIntoView({ block: 'center' });
    });
    const apagar = document.createElement('button'); apagar.type = 'button'; apagar.className = 'botao-secundario'; apagar.textContent = 'Apagar';
    apagar.addEventListener('click', async () => {
      try {
        if (await comPin('Apagar cena', `Apagar "${c.nome}"? O link dela para de funcionar.`, 'Apagar',
          () => chamar('POST', '/api/extras/cenas/apagar', { nome: c.nome }))) carregarCenas();
      } catch (e) { mostrar($('statusCena'), textoErro(e)); }
    });
    const botoes = document.createElement('div'); botoes.className = 'cena-linha'; botoes.append(editar, apagar);
    linha.append(nome, botoes);
    lista.append(linha);
  }
}

$('formCena').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const nome = $('nomeCena').value.trim();
  if (!nome) { mostrar($('statusCena'), 'Dê um nome à cena.'); return; }
  if (!acoesCena.length) { mostrar($('statusCena'), 'Adicione pelo menos uma ação.'); return; }
  try {
    const r = await comPin('Criar cena', `Criar a cena "${nome}"?`, 'Criar', () => chamar('POST', '/api/extras/cenas/criar', { nome, acoes: { acoes: acoesCena } }));
    if (!r) return;
    mostrar($('statusCena'), `Link (guarde agora, não aparece de novo): POST ${location.origin}/cena/${r.token}`);
    acoesCena = []; $('nomeCena').value = ''; desenharCena();
    carregarCenas();
  } catch (e) { mostrar($('statusCena'), textoErro(e)); }
});

// Roda as ações na TV sem salvar (o mesmo caminho e as mesmas Confirmações de uma cena de verdade).
$('btnTestarCena').addEventListener('click', async () => {
  if (!acoesCena.length) { mostrar($('statusCena'), 'Adicione pelo menos uma ação.'); return; }
  try {
    const r = await chamar('POST', '/api/extras/cenas/testar', { acoes: { acoes: acoesCena } });
    mostrar($('statusCena'), r.recusadas && r.recusadas.length ? 'Recusado: ' + r.recusadas.join('; ') : 'Enviado para a TV.');
  } catch (e) { mostrar($('statusCena'), textoErro(e)); }
});

desenharCena();

// ---------- loja curada ----------

async function carregarLoja() {
  const vale = novoPedido('loja');
  const r = await chamar('GET', '/api/extras/loja');
  if (!vale()) return;
  const lista = $('listaLoja');
  lista.replaceChildren();
  for (const a of r.apps) {
    const linha = document.createElement('div'); linha.className = 'linha-registro';
    const nome = document.createElement('strong'); nome.textContent = a.nome + (a.instalado ? ' (instalado)' : '');
    const desc = document.createElement('span'); desc.className = 'quando'; desc.textContent = a.descricao;
    // o endereço do GitHub vira uma linha menor: a pessoa lê primeiro o que o app faz, o endereço é só conferência
    const repo = document.createElement('span'); repo.className = 'loja-repo'; repo.textContent = `github.com/${a.repo}`;
    // Instalar é a ação principal do cartão (botão cheio); Atualizar, que já está instalado, fica discreto
    const botao = document.createElement('button'); botao.type = 'button'; botao.className = a.instalado ? 'botao-secundario' : 'botao-primario';
    botao.textContent = a.instalado ? 'Atualizar' : 'Instalar';
    botao.addEventListener('click', async () => {
      try {
        const res = await comPin(botao.textContent, `Baixar ${a.nome} do GitHub e instalar na TV? Pode levar alguns minutos.`, botao.textContent,
          () => chamar('POST', '/api/extras/loja/instalar', { id: a.id }));
        if (res) { mostrar($('statusLoja'), res.resultado); carregarLoja(); }
      } catch (e) { mostrar($('statusLoja'), textoErro(e)); }
    });
    linha.append(nome, desc, repo, botao);
    if (a.extra) {   // ideia 69: repositório somado pela pessoa pode sair da lista
      const tirar = document.createElement('button'); tirar.type = 'button'; tirar.className = 'botao-secundario';
      tirar.textContent = 'Tirar';
      tirar.addEventListener('click', () => mudarRepoLoja(a.repo, true, tirar));
      linha.append(tirar);
    }
    lista.append(linha);
  }
}

async function mudarRepoLoja(repo, remover, botao) {
  try {
    const res = await comPin(remover ? 'Tirar' : 'Somar', remover ? `Tirar ${repo} da loja?` : `Somar ${repo} à loja? A TV vai aceitar instalar o que esse projeto publicar.`,
      remover ? 'Tirar' : 'Somar', () => chamar('POST', '/api/extras/loja/repo', { repo, remover }));
    if (res) { if (!remover) $('repoLoja').value = ''; carregarLoja(); }
  } catch (e) { mostrar($('statusLoja'), textoErro(e)); }
  if (botao) botao.disabled = false;
}

$('formRepoLoja').addEventListener('submit', (ev) => {
  ev.preventDefault();
  const repo = $('repoLoja').value.trim();
  if (repo) mudarRepoLoja(repo, false);
});

// ---------- acordar o computador ----------

$('formWol').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  try { await chamar('POST', '/api/extras/wol', { mac: $('macWol').value, ip: $('ipWol').value.trim() }); mostrar($('statusWol'), 'Guardado na TV.'); }
  catch (e) { mostrar($('statusWol'), textoErro(e)); }
});
$('btnAcordar').addEventListener('click', async () => {
  try { await chamar('POST', '/api/extras/acordar'); mostrar($('statusWol'), 'Pacote enviado. O PC precisa estar no cabo e com Wake-on-LAN ligado.'); }
  catch (e) { mostrar($('statusWol'), textoErro(e)); }
});

// ---------- sua turma do Discord (tela Jogos) ----------
// O "Chamar a turma" da TV só aparece com o webhook de um canal guardado. A TV nunca devolve o webhook (o GET só diz se
// existe): o campo fica sempre vazio e só vai no POST quando preenchido, para guardar o ID sem apagar o webhook de antes.

/** [gravado] = o que acabou de ser aceito: a volta à página e o "Tirar webhook" não apagam o que está digitado e não foi salvo. */
function mostrarTurma(t, gravado = {}) {
  campoDaTv($('idTurma'), t.servidor || '', 'servidor' in gravado);
  if (gravado.webhook) $('webhookTurma').value = '';
  mostrar($('turmaWebhookEstado'), t.webhook ? 'Webhook guardado na TV (por segurança, ele não aparece aqui).'
    : 'Sem webhook: o botão Chamar a turma não aparece na TV.');
  $('btnTirarWebhookTurma').hidden = !t.webhook;
}

async function carregarTurma() {
  const atual = novoPedido('turma');
  const t = await chamar('GET', '/api/extras/turma');
  if (atual()) mostrarTurma(t);
}

async function guardarTurma(corpo) {
  try { const t = await chamar('POST', '/api/extras/turma', corpo); novoPedido('turma'); mostrarTurma(t, corpo); mostrar($('statusTurma'), 'Guardado na TV.'); }
  catch (e) { mostrar($('statusTurma'), textoErro(e)); }
}

$('formTurma').addEventListener('submit', (ev) => {
  ev.preventDefault();
  const corpo = { servidor: $('idTurma').value.trim() };
  const webhook = $('webhookTurma').value.trim();
  if (webhook) corpo.webhook = webhook;
  guardarTurma(corpo);
});
$('btnTirarWebhookTurma').addEventListener('click', () => guardarTurma({ webhook: '' }));

// ---------- testador de teclas e diário de DNS ----------

// Uma leitura por vez (03/12/2026): cada clique começava outra volta de 1 s (2 cliques = 2 pedidos por segundo) e uma
// leitura que falhava (demorou, TV ocupada, Wi-Fi piscou) matava a volta calada, com a saída parada em "Armado".
// Agora o clique novo cancela a volta anterior (pela geração) e o erro aparece na saída enquanto a volta tenta de novo.
let timerTeclas = null;
let geracaoTeclas = 0;
$('btnTeclas').addEventListener('click', async () => {
  clearTimeout(timerTeclas);
  const minha = ++geracaoTeclas;
  try {
    await chamar('POST', '/api/extras/teclas/armar');
    if (minha !== geracaoTeclas) return;
    // Saída própria (Sala 03/12, item 400): na #saidaExtras, a volta de 1 s apagava o diário de DNS logo depois de aparecer.
    const saida = $('saidaTeclas');
    mostrar(saida, 'Armado. Aperte os botões do controle...');
    const fim = Date.now() + 120000;
    const ler = async () => {
      if (minha !== geracaoTeclas) return;
      try {
        const r = await chamar('GET', '/api/extras/teclas');
        if (minha !== geracaoTeclas) return;
        saida.textContent = r.teclas.length ? r.teclas.map((t) => `${t.nome} (${t.codigo}) ${t.acao}${t.remapeada ? ' remapeada' : ''} · ${t.aparelho}`).join('\n')
          : 'Armado. Aperte os botões do controle...';
      } catch (e) {
        if (minha !== geracaoTeclas) return;
        mostrar(saida, textoErro(e));
      }
      if (Date.now() < fim && abaAberta('extras')) timerTeclas = setTimeout(ler, 1000);
    };
    ler();
  } catch (e) { if (minha === geracaoTeclas) mostrar($('saidaTeclas'), textoErro(e)); }
});

// Outros dias (caça 03/12/2026): a TV guarda 7 dias e a rota aceita ?dia=, mas o painel só pedia o de hoje. O seletor ao
// lado do botão aparece com os dias guardados depois da primeira leitura (que pede o PIN); trocar o dia vai direto
// enquanto a sessão está confirmada e só pede o PIN de novo se a TV pedir.

/** "2026-12-02" -> "qua., 2 de dez." na língua do painel (o valor da opção continua a data). */
function rotuloDiaDiario(dia) {
  const d = new Date(dia + 'T12:00:00');
  return isNaN(d) ? dia : d.toLocaleDateString(localPainel(), { weekday: 'short', day: 'numeric', month: 'short' });
}

/** Enche o seletor com os dias guardados (o mais novo primeiro) e marca o que está na tela. */
function desenharDiasDiario(r) {
  if (!Array.isArray(r.dias) || !r.dia) return;
  const sel = $('diaDiarioDns');
  const dias = [...new Set([r.dia, ...r.dias])].sort().reverse();
  sel.replaceChildren(...dias.map((d) => {
    const o = document.createElement('option');
    o.value = d;
    o.textContent = rotuloDiaDiario(d);
    return o;
  }));
  sel.value = r.dia;
  sel.hidden = false;
}

/** Mostra o diário de [dia] (sem dia = hoje, pelo botão, que confirma com o PIN). */
async function verDiarioDns(dia) {
  const pedir = () => chamar('GET', '/api/extras/diario' + (dia ? '?dia=' + encodeURIComponent(dia) : ''));
  const confirmarPin = () => comPin('Diário de acessos', dia ? 'Ver os nomes que cada app consultou neste dia?'
    : 'Ver os nomes que cada app consultou hoje?', 'Ver', pedir);
  try {
    let r;
    if (!dia) r = await confirmarPin();
    else {
      try { r = await pedir(); } catch (e) { if (e instanceof PrecisaPin) r = await confirmarPin(); else throw e; }
    }
    if (!r) return;
    desenharDiasDiario(r);
    mostrar($('saidaExtras'), r.linhas.length ? r.linhas.map((l) => `${String(l.vezes).padStart(5)}  ${l.nome}  (${l.app})`).join('\n')
      : (r.erro || (dia ? 'Nada registrado neste dia.' : 'Nada registrado hoje. A chave do diário está ligada?')));
  } catch (e) { mostrar($('saidaExtras'), textoErro(e)); }
}
$('btnDiarioDns').addEventListener('click', () => verDiarioDns());
$('diaDiarioDns').addEventListener('change', () => verDiarioDns($('diaDiarioDns').value));

$('btnApagarDiario').addEventListener('click', async () => {
  try {
    if (await comPin('Apagar diário', 'Apagar todo o diário de acessos guardado na TV?', 'Apagar', () => chamar('POST', '/api/extras/diario/apagar')))
      mostrar($('saidaExtras'), 'Diário apagado.');
  } catch (e) { mostrar($('saidaExtras'), textoErro(e)); }
});

// ---------- 2ª leva (10/11/2026): hora de dormir, tocando agora, recado por link, caches, consumo ----------

const DIAS = ['Domingo', 'Segunda', 'Terça', 'Quarta', 'Quinta', 'Sexta', 'Sábado'];

/** Uma linha por dia, com início e fim; os dois vazios = segue o padrão. */
function desenharDias(dias, gravou = false) {
  const lista = $('dormirDias');
  const naTela = () => [...lista.querySelectorAll('input')].map((i) => i.value).join(',');
  if (!gravou && lista.dataset.daTv !== undefined && naTela() !== lista.dataset.daTv) return;   // horário digitado e não salvo fica
  lista.replaceChildren();
  DIAS.forEach((nome, d) => {
    const linha = document.createElement('p');
    linha.className = 'aviso';
    const ini = document.createElement('input'); ini.type = 'time'; ini.dataset.dia = d; ini.dataset.campo = 'inicio';
    const fim = document.createElement('input'); fim.type = 'time'; fim.dataset.dia = d; fim.dataset.campo = 'fim';
    ini.setAttribute('aria-label', nome + ': início'); fim.setAttribute('aria-label', nome + ': fim');
    if (dias[d]) { ini.value = hhmm(dias[d].inicio); fim.value = hhmm(dias[d].fim); }
    linha.append(nome.padEnd(8, ' ') + ' ', ini, ' até ', fim);
    lista.append(linha);
  });
  lista.dataset.daTv = naTela();
}

/** Os 7 dias para mandar: os dois horários preenchidos = horário próprio; senão null (segue o padrão). */
function lerDias() {
  return DIAS.map((_, d) => {
    const i = document.querySelector(`#dormirDias input[data-dia="${d}"][data-campo="inicio"]`).value;
    const f = document.querySelector(`#dormirDias input[data-dia="${d}"][data-campo="fim"]`).value;
    return i && f ? { inicio: minutos(i), fim: minutos(f) } : null;
  });
}

$('btnDormir').addEventListener('click', async () => {
  if (!$('dormirInicio').value || !$('dormirFim').value) return;   // idem
  const corpo = { inicio: minutos($('dormirInicio').value), fim: minutos($('dormirFim').value),
    teto: Number($('dormirTeto').value), apps: $('dormirApps').value, dias: lerDias() };
  try {
    const r = await comPin('Hora de dormir', 'Salvar o horário, o teto do volume e os apps liberados', 'Salvar',
      () => chamar('POST', '/api/extras/dormir', corpo));
    if (r) { carregarChavesExtras(r, 'dormir'); mostrar($('statusDormir'), 'Salvo.'); }
  } catch (e) { mostrar($('statusDormir'), textoErro(e)); }
});

async function verTocando() {
  try {
    const t = await chamar('GET', '/api/extras/tocando');
    $('tocandoExtras').textContent = !t.ligado ? 'Ligue a chave "Tocando agora" para ver o que está tocando.'
      : t.nada ? (t.acesso ? 'Nada tocando.' : 'A TV ainda não deu acesso às sessões de mídia (o acesso avançado do Sofaly precisa estar ligado).')
      : `${t.tocando ? '▶' : '⏸'} ${t.titulo || '(sem título)'}${t.artista ? ' — ' + t.artista : ''} · ${t.app}`;
  } catch (e) { $('tocandoExtras').textContent = textoErro(e); }
}
$('btnTocando').addEventListener('click', verTocando);
for (const b of document.querySelectorAll('[data-tocando]')) {
  b.addEventListener('click', async () => {
    try { await chamar('POST', '/api/extras/tocando', { acao: b.dataset.tocando }); setTimeout(verTocando, 800); }
    catch (e) { $('tocandoExtras').textContent = textoErro(e); }
  });
}

// Ouvir no celular (21/11/2026): toca no celular a rádio ou o episódio que a TV tocou por último, do mesmo ponto.
$('btnOuvirCelular').addEventListener('click', async () => {
  const audio = $('audioCelular');
  try {
    const o = await chamar('GET', '/api/extras/ouvir');
    if (o.nada || !o.url) { $('ouvirCelular').textContent = 'Nada tocou na TV ainda.'; return; }
    $('ouvirCelularTipo').textContent = o.tipo === 'radio' ? 'Rádio' : 'Podcast';
    $('ouvirCelularTitulo').textContent = o.nome + (o.de ? ' · ' + o.de : '');
    $('ouvirCelularNome').hidden = false;
    audio.hidden = false;
    audio.src = o.url;
    // Podcast: pula para onde a TV parou assim que o celular souber a duração.
    if (o.tipo === 'podcast' && o.ms > 0) audio.addEventListener('loadedmetadata', () => { audio.currentTime = o.ms / 1000; }, { once: true });
    await audio.play();
  } catch (e) { $('ouvirCelular').textContent = textoErro(e); }
});

$('btnRecadoLink').addEventListener('click', async () => {
  try {
    const r = await comPin('Recado por link', 'Gerar um link novo (o anterior para de funcionar)', 'Gerar',
      () => chamar('POST', '/api/extras/recado-link'));
    if (!r) return;
    const url = `${location.origin}/recado/${r.token}`;
    // Exemplo pronto para o Home Assistant (rest_command) e para o curl.
    mostrar($('saidaRecadoLink'), `${url}\n\nHome Assistant (configuration.yaml):\nrest_command:\n  recado_tv:\n    url: "${url}"\n` +
      `    method: POST\n    content_type: "application/json"\n    payload: '{"title":"Casa","message":"{{ texto }}","duration":15}'\n\n` +
      `curl -X POST -H "Content-Type: application/json" -d '{"message":"Jantar pronto!"}' ${url}`);
  } catch (e) { mostrar($('saidaRecadoLink'), textoErro(e)); }
});

// ---------- diário da TV e webhook (ideias 58 e 59) ----------

const NOMES_ORIGEM = { painel: 'painel', claude: 'Claude', adb: 'adb', tv: 'TV' };

$('btnDiario').addEventListener('click', async () => {
  try {
    const d = await chamar('GET', '/api/extras/diario-tv');
    // "Desfazer" uma mudança lê o diário de novo: o link digitado e as origens marcadas, ainda não salvos, ficam.
    const intocado = $('campoWebhook').value === ($('campoWebhook').dataset.daTv || '');
    campoDaTv($('campoWebhook'), d.webhook || '');
    if (intocado) for (const c of $('origensWebhook').querySelectorAll('input')) c.checked = d.origens.includes(c.value);
    if (d.webhook && d.ultimo) mostrar($('statusWebhook'), 'Última chamada do link: ' + d.ultimo);
    const linhas = d.itens.map((i) => {
      const quando = new Date(i.quando).toLocaleString(localPainel(), { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' });
      return `${quando}  ${NOMES_ORIGEM[i.origem] || i.origem}  ${i.acao}${i.resultado ? ' → ' + i.resultado : ''}`;
    });
    mostrar($('saidaDiario'), linhas.length ? linhas.join('\n') : 'Nada no diário ainda.');
    desenharDesfazer(d.passos || []);
  } catch (e) { mostrar($('saidaDiario'), textoErro(e)); }
});

// Elevação 2.11: cada mudança feita nas telas da TV, com "Desfazer" (pede o PIN; PainelExtras "desfazer").
const NOMES_CATEGORIA = { ajuste: 'Ajuste', organizacao: 'Organização', automacao: 'Automação', limpeza: 'Limpeza' };

function desenharDesfazer(passos) {
  const lista = $('listaDesfazer');
  lista.replaceChildren();
  lista.hidden = false;
  if (!passos.length) { const p = document.createElement('p'); p.className = 'aviso'; p.textContent = 'Nenhuma mudança para desfazer.'; lista.append(p); return; }
  for (const p of passos) {
    const linha = document.createElement('div'); linha.className = 'linha-registro';
    const titulo = document.createElement('strong'); titulo.textContent = p.rotulo;
    const quando = new Date(p.quando).toLocaleString(undefined, { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' });
    const det = document.createElement('span'); det.textContent = (NOMES_CATEGORIA[p.categoria] || p.categoria) + ' · ' + quando;
    linha.append(titulo, det);
    if (p.desfeito) {
      const s = document.createElement('span'); s.className = 'aviso'; s.textContent = 'Desfeita'; linha.append(s);
    } else {
      const b = document.createElement('button'); b.type = 'button'; b.className = 'botao-secundario'; b.textContent = 'Desfazer';
      b.addEventListener('click', async () => {
        try {
          const r = await comPin('Desfazer', p.rotulo, 'Desfazer', () => chamar('POST', '/api/extras/desfazer', { id: p.id }));
          if (!r) return;
          mostrar($('statusDesfazer'), r.ficaram ? 'Desfeito em parte: algumas coisas já tinham mudado de novo.' : 'Desfeito.');
          $('btnDiario').click();
        } catch (e) { mostrar($('statusDesfazer'), textoErro(e)); }
      });
      linha.append(b);
    }
    lista.append(linha);
  }
}

$('btnWebhook').addEventListener('click', async () => {
  const url = $('campoWebhook').value.trim();
  const origens = [...$('origensWebhook').querySelectorAll('input:checked')].map((c) => c.value);
  if (url && !origens.length) { mostrar($('statusWebhook'), 'Marque ao menos uma origem.'); return; }
  try {
    const r = await comPin('Link do diário', url ? 'A TV vai chamar ' + url : 'Desligar o link', url ? 'Salvar' : 'Desligar',
      () => chamar('POST', '/api/extras/diario/webhook', { url, origens }));
    if (r) mostrar($('statusWebhook'), url ? 'Salvo.' : 'Desligado.');
  } catch (e) { mostrar($('statusWebhook'), textoErro(e)); }
});

$('btnCaches').addEventListener('click', async () => {
  mostrar($('saidaManutencao'), 'Limpando (pode levar alguns segundos)...');
  try { const r = await chamar('POST', '/api/extras/caches/limpar'); mostrar($('saidaManutencao'), r.resultado); carregarChavesExtras(); }
  catch (e) { mostrar($('saidaManutencao'), textoErro(e)); }
});

$('btnConsumo').addEventListener('click', async () => {
  try {
    const r = await chamar('GET', '/api/extras/consumo?dias=' + $('diasConsumo').value);
    mostrar($('saidaManutencao'), r.erro ? 'Erro: ' + r.erro
      : `Total: ${r.total}\n` + (r.apps.map((a) => `${a.texto.padStart(10)}  ${a.nome}`).join('\n') || 'nada medido ainda'));
  } catch (e) { mostrar($('saidaManutencao'), textoErro(e)); }
});

// ---------- casa (Home Assistant; PainelExtras "casa/*", CasaHA.kt) ----------

/** Estados do Home Assistant que aparecem para todo aparelho; os outros (valor de sensor, "heat"...) ficam como vêm. */
const ESTADO_CASA = { on: 'ligado', off: 'desligado', unavailable: 'fora do ar', unknown: 'sem leitura' };

async function carregarCasa(gravou = false) {   // [gravou]: endereço salvo ou esquecido agora
  const vale = novoPedido('casa');
  const r = await chamar('GET', '/api/extras/casa');
  if (!vale() && !gravou) return;   // a de quem gravou desenha sempre: é ela que diz que os campos foram salvos
  // Ligar uma luz lê a casa de novo: o que está digitado e ainda não foi salvo fica.
  campoDaTv($('casaEndereco'), r.endereco || '', gravou);
  campoDaTv($('casaSensor'), r.campainha || '', gravou === 'tudo');
  campoDaTv($('casaCamera'), r.camera || '', gravou === 'tudo');
  campoDaTv($('casaPessoa'), r.pessoa || '', gravou === 'tudo');
  campoDaTv($('casaAlarme'), r.alarme || '', gravou === 'tudo');
  const lista = $('listaCasa');
  lista.replaceChildren();
  if (r.erroCasa) mostrar($('statusCasa'), r.erroCasa);
  if (!r.configurado) { const p = document.createElement('p'); p.className = 'aviso'; p.textContent = 'Ainda não configurado.'; lista.append(p); return; }
  for (const a of (r.aparelhos || [])) {
    const linha = document.createElement('div'); linha.className = 'linha-registro';
    const d = a.id.split('.')[0];
    // Ideia 51: sensor mostra o valor; ar-condicionado, a temperatura pedida e a do ambiente.
    let estado = a.valor || a.estado;
    if (d === 'climate' && a.estado !== 'off' && a.alvo != null) estado = `${a.estado} ${a.alvo}°` + (a.atual != null ? ` (ambiente ${a.atual}°)` : '');
    // 21/11/2026: o estado cru do Home Assistant ("unavailable") vira palavra da casa, num span próprio (o i18n traduz).
    const nome = document.createElement('strong'); nome.textContent = `${a.nome} · `;
    // Cena e script no Home Assistant têm como estado a data da última vez em que rodaram (ISO crua): vira dia e hora curtos, no idioma do navegador.
    let textoEstado = ESTADO_CASA[estado] || estado;
    if (/^\d{4}-\d\d-\d\dT/.test(String(estado))) {
      const quando = new Date(estado);
      if (!isNaN(quando)) textoEstado = quando.toLocaleString(undefined, { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
    }
    const est = document.createElement('span'); est.textContent = textoEstado; nome.append(est);
    if (d === 'sensor' || d === 'binary_sensor') { linha.append(nome); lista.append(linha); continue; }
    const acao = d === 'camera' ? 'ver' : (d === 'scene' || d === 'script') ? 'ligar' : 'alternar';
    const b = document.createElement('button'); b.type = 'button'; b.className = 'botao-secundario';
    b.textContent = acao === 'ver' ? 'Ver na TV' : acao === 'ligar' ? 'Rodar' : 'Ligar/desligar';   // ideia 52: câmera
    b.addEventListener('click', async () => {
      try { await chamar('POST', '/api/extras/casa/acionar', { id: a.id, acao }); carregarCasa().catch((e) => mostrar($('statusCasa'), textoErro(e))); }
      catch (e) { mostrar($('statusCasa'), textoErro(e)); }
    });
    linha.append(nome, b);
    lista.append(linha);
  }
}

$('formCasa').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  const endereco = $('casaEndereco').value, token = $('casaToken').value;
  try {
    if (await comPin('Home Assistant', 'Guardar o endereço e a chave de acesso na TV?', 'Guardar',
      () => chamar('POST', '/api/extras/casa/config', { endereco, token }))) {
      $('casaToken').value = ''; mostrar($('statusCasa'), 'Guardado.'); casaCena = null; carregarCasa('endereco').catch((e) => mostrar($('statusCasa'), textoErro(e)));
    }
  } catch (e) { mostrar($('statusCasa'), textoErro(e)); }
});

$('formCampainha').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  try {
    if (await comPin('Campainha', 'Mostrar a câmera na TV quando a campainha tocar?', 'Salvar',
      () => chamar('POST', '/api/extras/casa/campainha', { sensor: $('casaSensor').value, camera: $('casaCamera').value })))
      mostrar($('statusCasa'), 'Campainha salva.');
  } catch (e) { mostrar($('statusCasa'), textoErro(e)); }
});

$('formAvisos').addEventListener('submit', async (ev) => {
  ev.preventDefault();
  try {
    if (await comPin('Avisos de segurança', 'Mostrar na TV, por cima de tudo, quando a câmera vir um desconhecido ou o alarme disparar?', 'Salvar',
      () => chamar('POST', '/api/extras/casa/avisos', { pessoa: $('casaPessoa').value, alarme: $('casaAlarme').value })))
      mostrar($('statusCasa'), 'Avisos de segurança salvos.');
  } catch (e) { mostrar($('statusCasa'), textoErro(e)); }
});

$('btnCasaEsquecer').addEventListener('click', async () => {
  try {
    if (await comPin('Esquecer', 'Apagar o endereço e a chave de acesso do Home Assistant da TV?', 'Apagar',
      () => chamar('POST', '/api/extras/casa/esquecer'))) { casaCena = null; carregarCasa('tudo').catch((e) => mostrar($('statusCasa'), textoErro(e))); }
  } catch (e) { mostrar($('statusCasa'), textoErro(e)); }
});

document.addEventListener('aba', (ev) => {
  if (ev.detail === 'extras') carregarCasa().catch((e) => mostrar($('statusCasa'), textoErro(e)));
});

// ---------- ícones da cruz (21/11/2026, PanelIcons.kt) ----------

// Nome de cada ícone na tela (o texto em português é a chave da tradução).
const NOMES_ICONES = {
  CONTINUAR: 'Continuar', ASSISTIR: 'Assistir', TV: 'TV', OUVIR: 'Ouvir', JOGAR: 'Jogar', APLICATIVOS: 'Aplicativos',
  SERIES: 'Séries', FILMES: 'Filmes', REDE: 'Na rede', ADDONS: 'Add-ons', RADIO: 'Rádio', PODCASTS: 'Podcasts',
  JOGOS: 'Jogos', SOFA: 'Sofá', TODOS_APPS: 'Todos os apps', PLUGIN: 'Plugin', DORMIR: 'Dormir', CENTRAL: 'Central de jogos',
  FERRAMENTAS: 'Ferramentas', DESPERTADOR: 'Despertador', CASA: 'Casa', CLIMA: 'Clima', AJUSTE: 'Ajuste fino', CONFIG: 'Configurações',
  PAINEL: 'Painel rápido', AJUDA: 'Ajuda', NAVEGADOR: 'Navegador',
};

document.addEventListener('aba', (ev) => { if (ev.detail === 'telainicial') carregarIcones(); });

async function carregarIcones() {
  const vale = novoPedido('icones');
  try { const r = await chamar('GET', '/api/extras/icons'); if (vale()) desenharIcones(r); }
  catch (e) { if (vale()) mostrar($('statusIcones'), textoErro(e)); }
}

async function mudarIcones(corpo) {
  try { desenharIcones(await chamar('POST', '/api/extras/icons', corpo)); mostrar($('statusIcones'), 'Salvo. A tela inicial muda quando voltar para ela.'); }
  catch (e) { mostrar($('statusIcones'), textoErro(e)); }
}

function desenharIcones(r) {
  novoPedido('icones');
  const estilos = new Map(r.styles.map((s) => [s.id, s]));
  const conjunto = $('cfgConjuntoIcones');
  conjunto.replaceChildren(...r.styles.map((s) => { const o = document.createElement('option'); o.value = s.id; o.textContent = s.name; return o; }));
  conjunto.value = r.set;
  conjunto.onchange = () => mudarIcones({ set: conjunto.value });
  const lista = $('listaIcones');
  lista.replaceChildren();
  for (const t of r.types) {
    const vale = estilos.get(t.style || r.set);
    const item = document.createElement('div'); item.className = 'icone-item' + (t.style ? ' trocado' : '');
    const previa = document.createElement('div'); previa.className = 'previa';
    if (vale && vale.image && (!vale.art || vale.art.includes(t.id))) {
      const img = document.createElement('img'); img.alt = ''; img.loading = 'lazy';
      img.src = `/api/extras/icons/image?style=${encodeURIComponent(vale.id)}&type=${encodeURIComponent(t.id)}`;
      previa.append(img);
    } else { const s = document.createElement('span'); s.textContent = vale ? vale.name : ''; previa.append(s); }
    const nome = document.createElement('strong'); nome.textContent = NOMES_ICONES[t.id] || t.id;
    const seguir = 'Seguir o conjunto';
    item.append(previa, nome, menu(NOMES_ICONES[t.id] || t.id, [['', seguir], ...r.styles.map((s) => [s.id, s.name])], t.style,
      (v) => mudarIcones({ type: t.id, style: v })));
    lista.append(item);
  }
}

// Outras casas (mesma ligação da tela da TV: código de 8 letras e 4 números conferidos por telefone). Tudo que liga ou
// remove pede o PIN. Enquanto há uma ligação aberta o painel pergunta à TV a cada 3,5 s; fora disso não pergunta nada.
let casasTimer = 0;
let casasFim = null;   // o resultado ("deu certo/errado") fica na tela até a pessoa fazer outra coisa
function pararCasas() { if (casasTimer) { clearInterval(casasTimer); casasTimer = 0; } }
function desenharCasas(r) {
  novoPedido('casas');
  const lista = $('listaCasas');
  lista.replaceChildren();
  if ((r.houses || []).length) {
    const h = document.createElement('h3'); h.textContent = 'Casas ligadas'; lista.append(h);
  }
  for (const c of r.houses || []) {
    const linha = document.createElement('div'); linha.className = 'cena-linha';
    const nome = document.createElement('span'); nome.textContent = c.name;
    const tirar = document.createElement('button'); tirar.type = 'button'; tirar.className = 'botao-secundario'; tirar.textContent = 'Remover';
    tirar.addEventListener('click', async () => {
      try {
        const feito = await comPin('Remover ' + c.name + '?', 'Outras casas', 'Remover',
          () => chamar('POST', '/api/houses/remove', { id: c.id }));
        if (feito) { desenharCasas(feito); }
      } catch (e) { mostrar($('statusCasas'), textoErro(e)); }
    });
    linha.append(nome, tirar);
    lista.append(linha);
  }
  const estado = $('estadoCasas');
  const fim = r.done || casasFim;
  if (r.done) casasFim = r.done;
  const titulo = $('tituloEstadoCasas'), codigo = $('codigoGrandeCasas'), texto = $('textoEstadoCasas');
  const confere = $('textoConfereCasas'), botoes = $('botoesCasas');
  codigo.hidden = true; confere.hidden = true; botoes.hidden = true; texto.textContent = ''; titulo.textContent = '';
  if (r.pending) {
    casasFim = null;
    const p = r.pending;
    // O texto inteiro de uma vez: o tradutor troca a frase pelo modelo da língua e põe o nome no lugar.
    titulo.textContent = p.kind === 'new' ? 'Ligar com ' + p.name + '?' : p.name + (p.kind === 'arrived' ? ' digitou o código' : ' confirmou. Confira os números aqui também');
    $('numerosCasas').textContent = p.numbers;
    confere.hidden = false; botoes.hidden = false;
    estado.hidden = false;
  } else if (r.code) {
    casasFim = null;
    titulo.textContent = 'Mostrar um código';
    codigo.textContent = r.code; codigo.hidden = false;
    texto.textContent = 'Leia este código para a outra casa. Na TV de lá: Configurações, Família, Outras casas, Digitar um código. Vale 10 minutos e uma vez só.';
    estado.hidden = false;
  } else if (r.waiting) {
    casasFim = null;
    texto.textContent = 'Esperando a outra TV confirmar…';
    estado.hidden = false;
  } else if (fim) {
    if (fim.error) texto.textContent = 'Não deu certo. Confira a internet e tente com um código novo.';
    else {
      titulo.textContent = 'Ligada com ' + fim.name + '. As duas TVs mostram estes números. Para assistir junto, abra um título e escolha Assistir junto.';
      codigo.textContent = fim.numbers; codigo.hidden = false;
    }
    estado.hidden = false;
  } else {
    estado.hidden = true;
  }
  // Pergunta de novo só enquanto a ligação está aberta (código, espera ou números na tela).
  if (r.code || r.waiting || r.pending) {
    if (!casasTimer) casasTimer = setInterval(() => { if ($('abaFamilia').hidden) pararCasas(); else if (document.visibilityState === 'visible') carregarCasas().catch(() => {}); }, 3500);
  } else pararCasas();
}
async function carregarCasas() {
  const vale = novoPedido('casas');
  const r = await chamar('GET', '/api/houses');
  if (vale()) desenharCasas(r);
}
async function agirCasas(titulo, texto, rotulo, caminho, corpo) {
  mostrar($('statusCasas'), '');
  try {
    const r = await comPin(titulo, texto, rotulo, () => chamar('POST', caminho, corpo));
    if (r) { casasFim = null; desenharCasas(r); }
  } catch (e) { mostrar($('statusCasas'), textoErro(e)); }
}
$('btnCasasMostrar').addEventListener('click', () => agirCasas('Mostrar um código', 'A outra casa digita na TV dela', 'Mostrar um código', '/api/houses/code'));
$('formCasasDigitar').addEventListener('submit', (ev) => {
  ev.preventDefault();
  const codigo = $('codigoCasas').value.trim();
  if (!codigo) { mostrar($('statusCasas'), 'Esse código não funcionou. Ele tem 8 letras e números e vale 10 minutos.'); return; }
  agirCasas('Digitar um código', 'O código que a outra TV está mostrando', 'Digitar um código', '/api/houses/use', { code: codigo });
});
$('btnCasasLigar').addEventListener('click', () => agirCasas($('tituloEstadoCasas').textContent, 'Se forem diferentes, cancele', 'Ligar', '/api/houses/confirm'));
$('btnCasasCancelar').addEventListener('click', async () => {
  mostrar($('statusCasas'), '');
  try { desenharCasas(await chamar('POST', '/api/houses/refuse')); } catch (e) { mostrar($('statusCasas'), textoErro(e)); }
});
document.addEventListener('aba', (ev) => { if (ev.detail === 'familia') carregarCasas().catch(() => {}); else pararCasas(); });
// O que a Sofy sabe (as mesmas 5 memórias da tela da TV). Cada linha: o que é, quanto ela já sabe e Esquecer (pede o PIN).
const MEMORIAS_SOFY = {
  use: ['Quando a TV fica em uso', 'Horas do dia aprendidas: '],
  network: ['O normal da rede desta casa', 'Sinais da rede com valor normal: '],
  people: ['Hábitos de cada pessoa', 'Perfis com hábitos: '],
  home: ['O dia normal desta casa', 'Dias de histórico: '],
  rules: ['Regras que ela descobriu', 'Regras conferindo as telas: '],
};
function desenharMemoriaSofy(r) {
  novoPedido('memoriaSofy');
  const lista = $('listaMemoriaSofy');
  lista.replaceChildren();
  for (const m of r.items || []) {
    const nomes = MEMORIAS_SOFY[m.id]; if (!nomes) continue;
    const linha = document.createElement('div'); linha.className = 'linha-registro prova';
    const texto = document.createElement('div'); texto.className = 'memoria-texto';
    const titulo = document.createElement('strong'); titulo.textContent = nomes[0];
    const det = document.createElement('span'); det.className = 'quando';
    // A frase inteira de uma vez (com o número): o tradutor troca pelo modelo da língua.
    det.textContent = m.count > 0 ? nomes[1] + m.count : 'Nada aprendido ainda';
    texto.append(titulo, det);
    const tirar = document.createElement('button'); tirar.type = 'button'; tirar.className = 'botao-secundario'; tirar.textContent = 'Esquecer';
    tirar.setAttribute('aria-label', 'Esquecer');
    tirar.disabled = !(m.count > 0);
    tirar.addEventListener('click', () => esquecerMemoriaSofy(m.id, 'Esquecer', nomes[0]));
    linha.append(texto, tirar);
    lista.append(linha);
  }
}
async function esquecerMemoriaSofy(id, titulo, texto) {
  try {
    const r = await comPin(titulo, texto, 'Esquecer', () => chamar('POST', '/api/sofy/memory/forget', { id }));
    if (r) { desenharMemoriaSofy(r); mostrar($('statusMemoriaSofy'), 'Esquecido. A Sofy recomeça a aprender.'); }
  } catch (e) { mostrar($('statusMemoriaSofy'), textoErro(e)); }
}
async function carregarMemoriaSofy() {
  const vale = novoPedido('memoriaSofy');
  try { const r = await chamar('GET', '/api/sofy/memory'); if (vale()) desenharMemoriaSofy(r); }
  catch (e) { if (vale()) mostrar($('statusMemoriaSofy'), textoErro(e)); }
}
$('btnEsquecerTudoSofy').addEventListener('click', () => esquecerMemoriaSofy('all', 'Esquecer tudo', 'A Sofy recomeça do zero'));
document.addEventListener('aba', (ev) => { if (ev.detail === 'sofy') carregarMemoriaSofy(); });
// Agenda da família (mesmo dado da tela da TV): a TV troca de perfil no horário. Gravar pede o PIN, como na TV (PIN dos pais).
let agendaFamilia = { entradas: [], perfis: [], max: 12 };
const NOMES_DIAS_AGENDA = { 127: 'Todos os dias', 62: 'Segunda a sexta', 65: 'Sábado e domingo' };
function horaAgenda(min) { return String(Math.floor(min / 60)).padStart(2, '0') + ':' + String(min % 60).padStart(2, '0'); }
function desenharAgendaFamilia() {
  const lista = $('listaAgendaFamilia');
  lista.replaceChildren();
  for (const e of agendaFamilia.entradas) {
    const linha = document.createElement('div'); linha.className = 'cena-linha';
    const texto = document.createElement('span');
    // Cada pedaço é um texto só (o tradutor troca pelo texto exato; hora e nome não se traduzem).
    const dias = document.createElement('span'); dias.textContent = NOMES_DIAS_AGENDA[e.dias] || 'Alguns dias';
    texto.append(horaAgenda(e.min) + ' · ' + e.nome + ' · ', dias);
    const apagar = document.createElement('button'); apagar.type = 'button'; apagar.className = 'botao-secundario'; apagar.textContent = 'Apagar';
    apagar.addEventListener('click', () => gravarAgendaFamilia((lista) => {
        const i = lista.findIndex((x) => x.conta === e.conta && x.dias === e.dias && x.min === e.min);
        return lista.filter((_, j) => j !== i);
      }, 'Apagar esta troca?',
      horaAgenda(e.min) + ' · ' + e.nome, 'Apagar'));
    linha.append(texto, apagar);
    lista.append(linha);
  }
  const sel = $('agendaConta'), escolhida = sel.value; sel.replaceChildren();
  for (const p of agendaFamilia.perfis) { const o = document.createElement('option'); o.value = p.conta; o.textContent = p.nome; sel.append(o); }
  if (agendaFamilia.perfis.some((p) => p.conta === escolhida)) sel.value = escolhida;   // apagar uma troca não muda de quem é a nova
  const h = $('agendaHora');
  if (!h.options.length) for (let m = 0; m < 24 * 60; m += 30) { const o = document.createElement('option'); o.value = m; o.textContent = horaAgenda(m); h.append(o); }
  if (!h.dataset.pronto) { h.value = String(14 * 60); h.dataset.pronto = '1'; }
}
/** A TV recebe a lista inteira: [mudar] parte da que está nela AGORA. A desta página pode ser velha, e a troca feita na TV
 *  com o painel aberto se perdia. */
async function gravarAgendaFamilia(mudar, titulo, texto, rotulo) {
  try {
    const feito = await comPin(titulo, texto, rotulo, async () => {
      const entradas = mudar((await chamar('GET', '/api/extras/agenda-familia')).entradas);
      return chamar('POST', '/api/extras/agenda-familia', { entradas: entradas.map(x => ({ conta: x.conta, dias: x.dias, min: x.min })) });
    });
    if (feito) { mostrar($('statusAgendaFamilia'), ''); await carregarAgendaFamilia(); }
  } catch (e) { mostrar($('statusAgendaFamilia'), textoErro(e)); }
}
async function carregarAgendaFamilia() {
  const atual = novoPedido('agendaFamilia');
  const r = await chamar('GET', '/api/extras/agenda-familia');
  if (!atual()) return;
  agendaFamilia = r;
  desenharAgendaFamilia();
}
$('formAgendaFamilia').addEventListener('submit', (ev) => {
  ev.preventDefault();
  if (agendaFamilia.entradas.length >= agendaFamilia.max) { mostrar($('statusAgendaFamilia'), 'A agenda está cheia (12 trocas).'); return; }
  if (!agendaFamilia.perfis.length) { mostrar($('statusAgendaFamilia'), 'Ainda não há perfis nesta TV (contas Google).'); return; }
  const conta = $('agendaConta').value;
  const nova = { conta, nome: '', dias: Number($('agendaDias').value), min: Number($('agendaHora').value) };
  gravarAgendaFamilia((lista) => [...lista, nova], 'Adicionar troca', 'De quem, que dias e que hora.', 'Adicionar troca');
});
document.addEventListener('aba', (ev) => { if (ev.detail === 'familia') carregarAgendaFamilia().catch(() => {}); });
