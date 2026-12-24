// Cartão "Pendrive e armazenamento" da aba Sistema (20/11/2026; paridade completa com StorageActivity em 11/12/2026;
// rotas em PainelStorage.kt). Modo do pendrive (comum, misto 25/50/75%, memória da TV), recomendação, medição de
// velocidade, cópia antes de formatar, área compartilhada e apps que podem ir para ele.
// Usa as funções globais do app.js: $, chamar, mostrar, confirmar, textoErro, tamanhoLegivel. Texto da TV só por textContent.
'use strict';

const MODO_STORAGE = { COMUM: 'Pendrive comum', MISTO: 'Misto', MEMORIA_TV: 'Memória da TV', DESCONHECIDO: 'Sem formato' };
const MOTIVO_STORAGE = {
  PEN_LENTO: 'este pendrive é lento, os apps ficariam travando',
  PEN_PEQUENO: 'menos de 8 GB, pequeno demais para ajudar',
  TV_FOLGADA: 'a TV ainda tem espaço, não vale apagar o pendrive',
  PEN_GRANDE: 'metade para apps, metade para gravações e arquivos',
  TV_APERTADA: 'a TV está quase cheia',
};
const MISTO_OPCOES = [25, 50, 75];
let timerStorage = null;
const mistoPorDisco = new Map();
let avisoBackupPendente = null;   // { disco, modo, comum, arquivos, bytes, destinos }

// Abrir Sistema solta também os eventos antigos da página (saude, extras, backup): só para de perguntar quem saiu dela.
document.addEventListener('aba', (ev) => { if (ev.detail === 'sistema') carregarStorage(); else if (paginaAtual !== 'sistema') pararStorage(); });

let tarefaStorage = false;   // a TV está copiando, formatando ou medindo: a pergunta de 5 em 5 s não para numa falha de rede
function pararStorage() {
  novoPedido('storage');   // a resposta que chegar depois de sair da página não religa a pergunta
  if (timerStorage) { clearTimeout(timerStorage); timerStorage = null; }
}

function botaoStorage(texto, perigo, acao) {
  const b = Object.assign(document.createElement('button'), { type: 'button', textContent: texto,
    className: perigo ? 'botao-perigo' : 'botao-secundario' });
  b.addEventListener('click', acao);
  return b;
}

async function confirmarEFormatarStorage(disco, modo, comum) {
  const status = $('statusStorage');
  try {
    const ok = await confirmar('Apagar o pendrive?', modo === 'COMUM'
      ? 'Tudo o que está nele será apagado. Como memória da TV, ele só funciona nesta TV. Se ele já tem apps, eles voltam para a TV antes.'
      : 'Tudo o que está nele será apagado. Como memória da TV, ele só funciona nesta TV e precisa ficar sempre ligado: se falhar ou for tirado, a TV pode não ligar até você desconectá-lo.',
      'Apagar e formatar', () => chamar('POST', '/api/storage/formatar', { disco, modo, comum }));
    if (ok) { avisoBackupPendente = null; carregarStorage(); }
  } catch (e) { mostrar(status, textoErro(e)); }
}

async function iniciarFormatacaoStorage(p, modo, comum) {
  const status = $('statusStorage');
  if (!p.temComum) { await confirmarEFormatarStorage(p.disco, modo, comum); return; }
  mostrar(status, 'Verificando arquivos do pendrive…');
  let insp;
  try { insp = await chamar('POST', '/api/storage/inspecionar', { disco: p.disco }); }
  catch (e) { mostrar(status, textoErro(e)); return; }
  if (insp && insp.ilegivel) {
    const pastas = Array.isArray(insp.pastas) && insp.pastas.length ? ' (' + insp.pastas.join(', ') + ')' : '';
    mostrar(status, 'Não foi possível ler todas as pastas do pendrive. Copie os arquivos pelo PC antes de formatar.' + pastas);
    return;
  }
  if (insp && insp.arquivos > 0) {
    avisoBackupPendente = { disco: p.disco, modo, comum, arquivos: insp.arquivos, bytes: insp.bytes || 0, destinos: insp.destinos || [] };
    mostrar(status, '');
    carregarStorage();
    return;
  }
  mostrar(status, '');
  await confirmarEFormatarStorage(p.disco, modo, comum);
}

function blocoBackupAntesDeFormatar(p) {
  if (!avisoBackupPendente || avisoBackupPendente.disco !== p.disco) return null;
  const info = avisoBackupPendente;
  const status = $('statusStorage');
  const caixa = document.createElement('div');
  caixa.className = 'storage-backup-caixa';
  const span = (texto) => Object.assign(document.createElement('span'), { textContent: texto });
  const msg = document.createElement('p');
  msg.className = 'aviso';
  msg.append(span('O pendrive tem arquivos. Copie antes ou continue para apagar tudo.'), ' (', tamanhoLegivel(info.bytes), ')');
  caixa.appendChild(msg);
  const acoes = document.createElement('div');
  acoes.className = 'botoes-linha';
  if (info.destinos.length) {
    for (const d of info.destinos) {
      const b = document.createElement('button');
      b.type = 'button';
      b.className = 'botao-primario';
      b.append(span('Copiar para'), ' ', span(d.nome));
      b.addEventListener('click', async () => {
        try {
          const ok = await confirmar('Copiar para', d.nome, 'Continuar',
            () => chamar('POST', '/api/storage/copiar', { disco: p.disco, contaId: d.id }), false);
          if (ok) { avisoBackupPendente = null; carregarStorage(); }
        } catch (e) { mostrar(status, textoErro(e)); }
      });
      acoes.appendChild(b);
    }
  } else {
    const dica = document.createElement('p');
    dica.className = 'aviso-curto';
    dica.textContent = 'Sem pasta de rede configurada para cópia automática. Você pode copiar pelo PC (Este Computador › a TV › Drive USB).';
    caixa.appendChild(dica);
  }
  acoes.appendChild(botaoStorage('Formatar sem copiar', true, () => confirmarEFormatarStorage(info.disco, info.modo, info.comum)));
  acoes.appendChild(botaoStorage('Cancelar', false, () => { avisoBackupPendente = null; carregarStorage(); }));
  caixa.appendChild(acoes);
  return caixa;
}

async function carregarStorage() {
  pararStorage();
  const atual = novoPedido('storage');
  const status = $('statusStorage');
  let r;
  try { r = await chamar('GET', '/api/storage'); } catch (e) {
    if (!atual()) return;
    mostrar(status, textoErro(e));
    if (tarefaStorage && !e.status) timerStorage = setTimeout(carregarStorage, 5000);
    return;
  }
  if (!atual()) return;
  if (!r || typeof r.shell !== 'boolean') { mostrar(status, textoErro(RESPOSTA_INCOMPLETA())); return; }
  if (!r.shell) { mostrar(status, 'Precisa do acesso avançado do Sofaly (Configurações › Sistema e avançado).'); return; }
  $('storageTv').textContent = `Memória da TV: ${tamanhoLegivel(r.livreTv)} livres de ${tamanhoLegivel(r.totalTv)}`;
  $('storageTv').style.setProperty('--usado', (r.totalTv > 0 ? 100 - (r.livreTv / r.totalTv) * 100 : 0) + '%');   // a barra embaixo do texto
  if (r.tarefa === 'copiar pen drive' && r.progresso && r.progresso.total > 0) {
    status.textContent = '';
    status.hidden = false;
    status.append(Object.assign(document.createElement('span'), { textContent: 'Copiando arquivos do pendrive…' }),
      ` ${tamanhoLegivel(r.progresso.feito)} / ${tamanhoLegivel(r.progresso.total)}`);
  } else if (r.tarefa) {
    mostrar(status, 'A TV está trabalhando nisso. Pode levar alguns minutos.');
  } else if (r.ultimo && r.ultimo.motivo === 'PEN_LENTO') {
    mostrar(status, 'Não deu: este pendrive grava devagar demais (menos de 10 MB/s) para virar memória da TV. Use como pendrive comum.');
  } else if (r.ultimo && r.ultimo.ok && r.ultimo.tarefa === 'copiar pen drive') {
    mostrar(status, 'Cópia concluída. Agora você já pode formatar o pendrive.');
  } else if (r.ultimo) {
    mostrar(status, r.ultimo.ok ? 'Pronto.' : `Não deu certo: ${r.ultimo.motivo}`);
  } else {
    mostrar(status, '');
  }
  let medindoStorage = false;
  const pens = $('storagePens');
  pens.replaceChildren();
  const listaPens = Array.isArray(r.pens) ? r.pens : [];
  if (!listaPens.length) {
    pens.appendChild(Object.assign(document.createElement('p'), { className: 'aviso-curto', textContent: 'Nenhum pendrive ligado na TV.' }));
  }
  for (const p of listaPens) {
    const bloco = document.createElement('div');
    bloco.className = 'linha-lista storage-pen';
    const span = (texto, classe) => Object.assign(document.createElement('span'), { textContent: texto, className: classe || '' });
    const t = document.createElement('p');
    t.append(span(`Pendrive · ${tamanhoLegivel(p.tamanho)}`), ' · ', span(MODO_STORAGE[p.modo] || p.modo));
    if (p.velocidade != null) t.append(' · ', `${p.velocidade.toFixed(1)} MB/s`);
    else if (p.medindo) { t.append(' · ', span('Medindo a velocidade…')); medindoStorage = true; }
    const rec = document.createElement('p');
    rec.className = 'aviso-curto';
    rec.append(span('Recomendado:'), ' ', span(MODO_STORAGE[p.recomendado]), ' · ', span(MOTIVO_STORAGE[p.motivo] || ''));

    const pct = mistoPorDisco.get(p.disco) || 50;
    const mistoCaixa = document.createElement('div');
    mistoCaixa.className = 'storage-misto';
    const mistoRotulo = span('Parte comum no modo misto', 'rotulo-campo');
    const chips = document.createElement('div');
    chips.className = 'rotina-chips';
    chips.setAttribute('role', 'group');
    chips.setAttribute('aria-label', 'Parte comum no modo misto');
    for (const v of MISTO_OPCOES) {
      const chip = document.createElement('button');
      chip.type = 'button';
      chip.className = 'chip-indice' + (v === pct ? ' atual' : '');
      chip.textContent = v + '%';
      chip.setAttribute('aria-pressed', String(v === pct));
      chip.addEventListener('click', () => { mistoPorDisco.set(p.disco, v); carregarStorage(); });
      chips.appendChild(chip);
    }
    mistoCaixa.append(mistoRotulo, chips);

    const botoes = document.createElement('div');
    botoes.className = 'botoes-linha';
    if (p.temComum) {
      botoes.appendChild(botaoStorage('Medir velocidade', false, async () => {
        try { await chamar('POST', '/api/storage/medir', { disco: p.disco }); carregarStorage(); }
        catch (e) { mostrar(status, textoErro(e)); }
      }));
    }
    if (p.modo !== 'COMUM') botoes.appendChild(botaoStorage(p.adotado ? 'Voltar a ser pendrive comum' : 'Usar como pendrive comum', true, () => iniciarFormatacaoStorage(p, 'COMUM', 100)));
    const bMisto = document.createElement('button');
    bMisto.type = 'button';
    bMisto.className = 'botao-perigo';
    bMisto.append(span('Usar como misto'), ` (${pct}%)`);
    bMisto.addEventListener('click', () => iniciarFormatacaoStorage(p, 'MISTO', pct));
    botoes.appendChild(bMisto);
    if (p.modo !== 'MEMORIA_TV') botoes.appendChild(botaoStorage('Usar como memória da TV', true, () => iniciarFormatacaoStorage(p, 'MEMORIA_TV', 0)));

    bloco.append(t, rec, mistoCaixa, botoes);
    const backupUi = blocoBackupAntesDeFormatar(p);
    if (backupUi) bloco.appendChild(backupUi);

    if (p.adotado && p.adotadoUuid) {
      const comp = document.createElement('div');
      comp.className = 'storage-compartilhado';
      const infoComp = document.createElement('span');
      infoComp.append(span('Área compartilhada (fotos, downloads e gravações)'), ' · ',
        span(r.primarioNoPen ? 'No pendrive' : 'Na TV', 'selo'));
      const alvoUuid = r.primarioNoPen ? null : p.adotadoUuid;
      const bComp = botaoStorage(r.primarioNoPen ? 'Trazer para a TV' : 'Levar para o pendrive', false, async () => {
        try {
          const ok = await confirmar('Mover a área compartilhada?',
            'Fotos, downloads e gravações mudam de lugar. Pode levar vários minutos; não tire o pendrive nem desligue a TV.',
            'Mover', () => chamar('POST', '/api/storage/compartilhado', { uuid: alvoUuid }));
          if (ok) carregarStorage();
        } catch (e) { mostrar(status, textoErro(e)); }
      });
      comp.append(infoComp, bComp);
      bloco.appendChild(comp);
    }

    pens.appendChild(bloco);
  }
  const temAdotado = listaPens.some((p) => p.adotado);
  const apps = $('storageApps');
  apps.replaceChildren();
  $('storageAppsTitulo').hidden = !temAdotado;
  if (temAdotado) {
    for (const a of (Array.isArray(r.apps) ? r.apps : [])) {
      const linha = document.createElement('div');
      linha.className = 'linha-lista';
      const nome = document.createElement('span');
      nome.append(Object.assign(document.createElement('span'), { textContent: a.nome }), ` · ${tamanhoLegivel(a.bytes)}`);
      if (a.noPen) nome.append(' · ', Object.assign(document.createElement('span'), { textContent: 'no pendrive' }));
      const b = botaoStorage(a.noPen ? 'Trazer para a TV' : 'Levar para o pendrive', false, async () => {
        try {
          const ok = await confirmar(a.noPen ? 'Trazer para a TV?' : 'Levar para o pendrive?',
            a.grande ? 'App grande: em pendrive lento a mudança pode passar de 10 minutos e já travou uma TV no meio. O app fecha enquanto é movido. Só continue com ninguém assistindo.'
              : `${a.nome} fecha enquanto é movido. Dá para desfazer depois.`, 'Mover',
            () => chamar('POST', '/api/storage/app', { pacote: a.pacote, externo: !a.noPen, confirmar: true }), a.grande);
          if (ok) carregarStorage();
        } catch (e) { mostrar(status, textoErro(e)); }
      });
      linha.append(nome, ' ', b);
      apps.appendChild(linha);
    }
  }
  tarefaStorage = !!r.tarefa || medindoStorage;
  if (tarefaStorage) timerStorage = setTimeout(carregarStorage, 5000);
}
