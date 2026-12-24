// Rotinas (horário que liga a TV, abre um app, roda uma cena ou desliga). Rotas em /api/routines (PanelRotinas.kt),
// as mesmas regras da tela da TV (RotinasActivity). Cartão na página "Casa e automações".
// Usa as globais do app.js: $, chamar, mostrar, confirmar, PrecisaPin, textoErro. Texto vindo da TV entra por textContent.
'use strict';

(function () {
  const DIAS = ['Dom', 'Seg', 'Ter', 'Qua', 'Qui', 'Sex', 'Sáb'];   // bit 0 = domingo (igual à TV)
  const ATALHOS = [['Todo dia', 0b1111111], ['Segunda a sexta', 0b0111110], ['Fim de semana', 0b1000001], ['Uma vez só', 0]];
  const ACOES = [['ligar', 'Ligar a TV'], ['abrir', 'Abrir um app'], ['desligar', 'Desligar a TV'], ['cena', 'Rodar uma cena']];
  const OCIOSO = [[0, 'Desligar já'], [30, 'Só se estiver parada há 30 min'], [60, 'Só se estiver parada há 1 h'], [120, 'Só se estiver parada há 2 h']];
  let estado = { rotinas: [], cenas: [], ociosoOpcoes: [0, 30, 60, 120] };
  let apps = null;
  let edicao = null;   // rotina em edição (id 0 = nova) ou null
  const rot = (metodo, rota, corpo) => chamar(metodo, '/api/routines' + rota, corpo);

  // Escrever pede o PIN de novo (o servidor exige: uma rotina liga e desliga a TV sozinha).
  async function comPin(fazer) {
    try { return await fazer(); } catch (e) {
      if (!(e instanceof PrecisaPin)) throw e;
      let r = null;
      const ok = await confirmar('Rotinas', 'Digite o PIN do painel para continuar.', 'Continuar', async () => { r = await fazer(); }, false);
      return ok ? r : null;
    }
  }

  const el = (tag, cls, texto) => { const n = document.createElement(tag); if (cls) n.className = cls; if (texto != null) n.textContent = texto; return n; };
  const rotuloAcao = (a) => (ACOES.find((x) => x[0] === a) || ['', a])[1];

  function selo(texto) { return el('span', 'selo', texto); }

  function diasDaRotina(r) {
    const caixa = el('span', 'rotina-dias');
    const atalho = ATALHOS.find((x) => x[1] === r.dias);
    if (atalho) { caixa.appendChild(selo(atalho[0])); return caixa; }
    DIAS.forEach((nome, d) => { if (r.dias & (1 << d)) caixa.appendChild(selo(nome)); });
    return caixa;
  }

  function linha(r) {
    const li = el('div', 'linha-registro rotina-linha' + (r.ativa ? '' : ' rotina-pausada'));
    li.appendChild(el('strong', 'rotina-hora', r.hora));
    const info = el('div', 'rotina-info');
    const acao = el('span', 'rotina-acao');
    acao.appendChild(el('span', '', rotuloAcao(r.acao)));
    if (r.acao === 'abrir' && r.app) acao.append(' ', el('span', 'rotina-alvo', r.app));
    if (r.acao === 'cena' && r.cena) acao.append(' ', el('span', 'rotina-alvo', r.cena));
    info.append(acao, diasDaRotina(r));
    if (r.acao === 'desligar' && r.ocioso) info.appendChild(el('span', 'quando', (OCIOSO.find((x) => x[0] === r.ocioso) || [0, ''])[1]));
    if (r.ativa && r.proxima) {
      const p = el('span', 'quando');
      p.append(el('span', '', 'Próxima'), ': ' + new Date(r.proxima).toLocaleString([], { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }));
      info.appendChild(p);
    }
    li.appendChild(info);

    const acoes = el('div', 'acoes');
    const sw = el('label', 'rotina-liga');
    const c = el('input'); c.type = 'checkbox'; c.checked = r.ativa; c.setAttribute('aria-label', 'Ativa');
    c.addEventListener('change', () => salvar({ id: r.id, ativa: c.checked }, c));
    sw.appendChild(c);
    const ed = el('button', 'botao-secundario', 'Editar'); ed.type = 'button';
    ed.addEventListener('click', () => abrirEditor(r));
    const ap = el('button', 'botao-perigo', 'Apagar'); ap.type = 'button';
    ap.addEventListener('click', () => apagar(r));
    acoes.append(sw, ed, ap);
    li.appendChild(acoes);
    return li;
  }

  function desenharLista() {
    novoPedido('rotinas');   // uma leitura velha que ainda está no ar não volta por cima desta
    const l = $('listaRotinas');
    l.textContent = '';
    estado.rotinas.forEach((r) => l.appendChild(linha(r)));
    $('rotinasVazio').hidden = estado.rotinas.length > 0;
  }

  async function carregar() {
    const vale = novoPedido('rotinas');
    try {
      const r = await rot('GET', '');
      if (!vale()) return;
      estado = r;
      desenharLista();
      mostrar($('statusRotinas'), '');
    } catch (e) { if (vale()) mostrar($('statusRotinas'), textoErro(e)); }
  }

  async function carregarApps() {
    // Falhou: não guarda a lista vazia (o editor ficava sem apps até recarregar a página).
    if (!apps) apps = ((await chamar('GET', '/api/apps')).apps || []).filter((a) => a.abrivel && !a.oculto).sort((a, b) => (a.nome || '').localeCompare(b.nome || ''));
    return apps;
  }

  function opcoes(sel, lista, valor) {
    sel.textContent = '';
    for (const [v, t] of lista) { const o = el('option', '', t); o.value = String(v); if (String(v) === String(valor)) o.selected = true; sel.appendChild(o); }
  }

  function mostrarCampos() {
    const a = $('rotAcao').value;
    $('rotCampoApp').hidden = a !== 'abrir';
    $('rotCampoCena').hidden = a !== 'cena';
    $('rotCampoOcioso').hidden = a !== 'desligar';
  }

  function marcarDias(mask) {
    document.querySelectorAll('#rotDias .chip-indice').forEach((b) => {
      const on = !!(mask & (1 << Number(b.dataset.dia)));
      b.classList.toggle('atual', on); b.setAttribute('aria-pressed', String(on));
    });
    document.querySelectorAll('#rotAtalhos .chip-indice').forEach((b) => b.classList.toggle('atual', Number(b.dataset.mask) === mask));
  }
  const lerDias = () => [...document.querySelectorAll('#rotDias .chip-indice.atual')].reduce((m, b) => m | (1 << Number(b.dataset.dia)), 0);

  function montarChips() {
    const d = $('rotDias'); d.textContent = '';
    DIAS.forEach((nome, i) => {
      const b = el('button', 'chip-indice', nome); b.type = 'button'; b.dataset.dia = String(i); b.setAttribute('aria-pressed', 'false');
      b.addEventListener('click', () => marcarDias(lerDias() ^ (1 << i)));
      d.appendChild(b);
    });
    const at = $('rotAtalhos'); at.textContent = '';
    ATALHOS.forEach(([nome, mask]) => {
      const b = el('button', 'chip-indice', nome); b.type = 'button'; b.dataset.mask = String(mask);
      b.addEventListener('click', () => marcarDias(mask));
      at.appendChild(b);
    });
  }

  async function abrirEditor(r) {
    edicao = r || { id: 0, hora: '07:00', dias: 0b1111111, acao: 'ligar', pacote: '', ocioso: 0, ativa: true, cena: '' };
    mostrar($('statusRotinaForm'), '');
    $('rotHora').value = edicao.hora;
    opcoes($('rotAcao'), ACOES, edicao.acao);
    opcoes($('rotOcioso'), OCIOSO, edicao.ocioso);
    const cenas = [['', 'Escolha…']].concat((estado.cenas || []).map((n) => [n, n]));
    if (edicao.cena && !cenas.some((c) => c[0] === edicao.cena)) cenas.push([edicao.cena, edicao.cena]);
    opcoes($('rotCena'), cenas, edicao.cena);
    $('rotAtiva').checked = edicao.ativa;
    marcarDias(edicao.dias);
    mostrarCampos();
    $('formRotina').hidden = false;
    $('btnNovaRotina').hidden = true;
    $('rotHora').focus();
    const minha = edicao;
    let lista = [];
    try { lista = await carregarApps(); } catch (e) { if (edicao === minha) mostrar($('statusRotinaForm'), textoErro(e)); }
    if (edicao !== minha) return;   // cancelou ou abriu outra rotina enquanto a lista vinha
    const itens = [['', 'Escolha…']].concat(lista.map((a) => [a.pacote, a.nome || a.pacote]));
    if (edicao.pacote && !lista.some((a) => a.pacote === edicao.pacote)) itens.push([edicao.pacote, edicao.app || edicao.pacote]);
    opcoes($('rotApp'), itens, edicao.pacote);
  }

  function fecharEditor() { edicao = null; $('formRotina').hidden = true; $('btnNovaRotina').hidden = false; }

  let salvandoForm = false;   // dois toques em Salvar criavam duas rotinas iguais
  async function salvar(r, caixa) {
    if (!caixa) { if (salvandoForm) return; salvandoForm = true; }
    try {
      const res = await comPin(() => rot('POST', '', r));
      if (!res) { if (caixa) caixa.checked = !caixa.checked; return; }
      estado = res; desenharLista();
      // Como no despertador: a chave da lista não fecha o editor; se é a mesma rotina, o editor acompanha.
      if (!caixa) fecharEditor(); else if (edicao && edicao.id === r.id) $('rotAtiva').checked = r.ativa;
      mostrar($('statusRotinas'), 'Rotina salva');
    } catch (e) {
      if (caixa) caixa.checked = !caixa.checked;
      mostrar(edicao && !caixa ? $('statusRotinaForm') : $('statusRotinas'), textoErro(e));
    } finally { if (!caixa) salvandoForm = false; }
  }

  function apagar(r) {
    confirmar('Apagar esta rotina?', 'Ela deixa de rodar.', 'Apagar', async () => {
      estado = await rot('POST', '/delete', { id: r.id });   // sem comPin: este quadro já pede o PIN
      desenharLista(); mostrar($('statusRotinas'), 'Rotina apagada');
      if (edicao && edicao.id === r.id) fecharEditor();
    });
  }

  $('btnNovaRotina').addEventListener('click', () => abrirEditor(null));
  $('btnCancelarRotina').addEventListener('click', fecharEditor);
  $('rotAcao').addEventListener('change', mostrarCampos);
  $('formRotina').addEventListener('submit', (ev) => {
    ev.preventDefault();
    const a = $('rotAcao').value, dias = lerDias();
    const r = { id: edicao.id, hora: $('rotHora').value, dias, acao: a, pacote: a === 'abrir' ? $('rotApp').value : '',
      cena: a === 'cena' ? $('rotCena').value : '', ocioso: a === 'desligar' ? Number($('rotOcioso').value) : 0, ativa: $('rotAtiva').checked };
    if (!r.hora) return mostrar($('statusRotinaForm'), 'Escolha a hora.');
    if (a === 'abrir' && !r.pacote) return mostrar($('statusRotinaForm'), 'Escolha um app.');
    if (a === 'cena' && !r.cena) return mostrar($('statusRotinaForm'), 'Escolha uma cena.');
    salvar(r, null);
  });
  montarChips();
  document.addEventListener('aba', (ev) => { if (ev.detail === 'casa') carregar(); });
})();
