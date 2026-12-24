// Despertador (alarmes completos na TV pelo painel web). Rotas /api/alarms e /api/alarms/delete (PanelAlarms.kt),
// seguindo as mesmas regras de Despertador e SomAlarme. Cartão na página "Casa e automações".
'use strict';

(function () {
  const DIAS = ['Dom', 'Seg', 'Ter', 'Qua', 'Qui', 'Sex', 'Sáb'];
  const ATALHOS = [['Todo dia', 0b1111111], ['Segunda a sexta', 0b0111110], ['Fim de semana', 0b1000001], ['Uma vez só', 0]];
  const SONS = [[0, 'Suave'], [1, 'Clássico'], [2, 'Sino'], [3, 'Último canal'], [4, 'Rádio'], [5, 'Podcast']];
  const RAMPAS = [[90, 'Subida em 1 min 30 s'], [120, 'Subida em 2 min']];
  let estado = { alarmes: [], cenas: [], rampas: [90, 120] };
  let edicao = null;

  async function comPin(fazer) {
    try { return await fazer(); } catch (e) {
      if (!(e instanceof PrecisaPin)) throw e;
      let r = null;
      const ok = await confirmar('Despertador', 'Digite o PIN do painel para continuar.', 'Continuar', async () => { r = await fazer(); }, false);
      return ok ? r : null;
    }
  }

  const el = (tag, cls, texto) => {
    const n = document.createElement(tag);
    if (cls) n.className = cls;
    if (texto != null) n.textContent = texto;
    return n;
  };
  const selo = (texto) => el('span', 'selo', texto);
  const rotuloSom = (s) => (SONS.find((x) => x[0] === Number(s)) || SONS[0])[1];
  const pad2 = (n) => String(Math.max(0, Number(n) || 0)).padStart(2, '0');

  function diasDoAlarme(a) {
    const caixa = el('span', 'rotina-dias');
    const mask = Number(a.dias) || 0;
    const atalho = ATALHOS.find((x) => x[1] === mask);
    if (atalho) { caixa.appendChild(selo(atalho[0])); return caixa; }
    DIAS.forEach((nome, d) => { if (mask & (1 << d)) caixa.appendChild(selo(nome)); });
    return caixa;
  }

  function linha(a) {
    const ativo = !!a.ativo;
    const li = el('div', 'linha-registro rotina-linha' + (ativo ? '' : ' rotina-pausada'));
    const horario = a.horario || (pad2(a.hora) + ':' + pad2(a.minuto));
    li.appendChild(el('strong', 'rotina-hora', horario));

    const info = el('div', 'rotina-info');
    const tit = el('span', 'rotina-acao');
    if (a.nome) tit.appendChild(el('span', '', a.nome));
    tit.append(a.nome ? ' ' : '', el('span', '', rotuloSom(a.som)));
    if (a.bomDia) tit.append(' ', selo('Bom dia'));
    if (a.cena) tit.append(' ', el('span', 'rotina-alvo', a.cena));
    info.append(tit, diasDoAlarme(a));
    if (ativo && a.proxima) {
      const p = el('span', 'quando');
      p.append(el('span', '', 'Próximo'), ': ' + new Date(a.proxima).toLocaleString([], { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }));
      info.appendChild(p);
    }
    li.appendChild(info);

    const acoes = el('div', 'acoes');
    const sw = el('label', 'rotina-liga');
    const c = el('input'); c.type = 'checkbox'; c.checked = ativo; c.setAttribute('aria-label', 'Ativo');
    c.addEventListener('change', () => salvar({ id: a.id, ativo: c.checked }, c));
    sw.appendChild(c);
    const ed = el('button', 'botao-secundario', 'Editar'); ed.type = 'button';
    ed.addEventListener('click', () => abrirEditor(a));
    const ap = el('button', 'botao-perigo', 'Apagar'); ap.type = 'button';
    ap.addEventListener('click', () => apagar(a));
    acoes.append(sw, ed, ap);
    li.appendChild(acoes);
    return li;
  }

  function desenharLista() {
    const l = $('listaAlarmes');
    l.textContent = '';
    novoPedido('alarmes');   // o que se desenha é o mais novo: uma leitura velha que ainda está no ar não volta por cima
    const lista = Array.isArray((estado || {}).alarmes) ? estado.alarmes : [];
    lista.forEach((a) => l.appendChild(linha(a)));
    $('alarmesVazio').hidden = lista.length > 0;
  }

  async function carregar() {
    const vale = novoPedido('alarmes');
    try {
      const r = await chamar('GET', '/api/alarms');
      if (!vale()) return;
      estado = r && typeof r === 'object' ? r : { alarmes: [], cenas: [], rampas: [90, 120] };
      desenharLista();
      mostrar($('statusAlarmes'), '');
    } catch (e) { if (vale()) mostrar($('statusAlarmes'), textoErro(e)); }
  }

  function opcoes(sel, lista, valor) {
    sel.textContent = '';
    for (const [v, t] of lista) {
      const o = el('option', '', t); o.value = String(v);
      if (String(v) === String(valor)) o.selected = true;
      sel.appendChild(o);
    }
  }

  function marcarDias(mask) {
    document.querySelectorAll('#almDias .chip-indice').forEach((b) => {
      const on = !!(mask & (1 << Number(b.dataset.dia)));
      b.classList.toggle('atual', on); b.setAttribute('aria-pressed', String(on));
    });
    document.querySelectorAll('#almAtalhosDias .chip-indice').forEach((b) => b.classList.toggle('atual', Number(b.dataset.mask) === mask));
  }
  const lerDias = () => [...document.querySelectorAll('#almDias .chip-indice.atual')].reduce((m, b) => m | (1 << Number(b.dataset.dia)), 0);

  function montarChips() {
    const d = $('almDias'); d.textContent = '';
    DIAS.forEach((nome, i) => {
      const b = el('button', 'chip-indice', nome); b.type = 'button'; b.dataset.dia = String(i); b.setAttribute('aria-pressed', 'false');
      b.addEventListener('click', () => marcarDias(lerDias() ^ (1 << i)));
      d.appendChild(b);
    });
    const at = $('almAtalhosDias'); at.textContent = '';
    ATALHOS.forEach(([nome, mask]) => {
      const b = el('button', 'chip-indice', nome); b.type = 'button'; b.dataset.mask = String(mask);
      b.addEventListener('click', () => marcarDias(mask));
      at.appendChild(b);
    });
  }

  function abrirEditor(a) {
    edicao = a || { id: 0, horario: '07:00', dias: 0b0111110, nome: '', ativo: true, som: 0, rampa: 90, bomDia: true, cena: '' };
    mostrar($('statusAlarmeForm'), '');
    $('almHora').value = edicao.horario || (pad2(edicao.hora) + ':' + pad2(edicao.minuto));
    $('almNome').value = edicao.nome || '';
    marcarDias(Number(edicao.dias) || 0);
    opcoes($('almSom'), SONS, edicao.som != null ? edicao.som : 0);
    const rampasLista = Array.isArray((estado || {}).rampas) && estado.rampas.length
      ? estado.rampas.map((s) => {
          const found = RAMPAS.find((x) => x[0] === Number(s));
          return found || [s, RAMPAS[0][1]];
        })
      : RAMPAS;
    opcoes($('almRampa'), rampasLista, edicao.rampa != null ? edicao.rampa : 90);
    $('almBomDia').checked = edicao.bomDia !== false;
    const cenasLista = [['', 'Nenhuma']].concat((Array.isArray((estado || {}).cenas) ? estado.cenas : []).map((n) => [n, n]));
    if (edicao.cena && !cenasLista.some((c) => c[0] === edicao.cena)) cenasLista.push([edicao.cena, edicao.cena]);
    opcoes($('almCena'), cenasLista, edicao.cena || '');
    $('editorAlarme').hidden = false;
    $('btnNovoAlarme').hidden = true;
    $('almHora').focus();
  }

  function fecharEditor() {
    edicao = null;
    $('editorAlarme').hidden = true;
    $('btnNovoAlarme').hidden = false;
  }

  let salvandoForm = false;   // dois toques em Salvar criavam dois alarmes iguais
  async function salvar(a, caixa) {
    if (!caixa) { if (salvandoForm) return; salvandoForm = true; }
    try {
      const res = await comPin(() => chamar('POST', '/api/alarms', a));
      if (!res) { if (caixa) caixa.checked = !caixa.checked; return; }
      estado = res; desenharLista();
      // A chave da lista não fecha o editor (perdia o que estava sendo mudado); se é o mesmo alarme, o editor acompanha.
      if (!caixa) fecharEditor(); else if (edicao && edicao.id === a.id) edicao = { ...edicao, ativo: a.ativo };
      mostrar($('statusAlarmes'), 'Alarme salvo');
    } catch (e) {
      if (caixa) caixa.checked = !caixa.checked;
      mostrar(edicao && !caixa ? $('statusAlarmeForm') : $('statusAlarmes'), textoErro(e));
    } finally { if (!caixa) salvandoForm = false; }
  }

  function apagar(a) {
    confirmar('Apagar este alarme?', 'Ele deixa de tocar.', 'Apagar', async () => {
      // Sem comPin: este quadro já pede o PIN quando a TV exige; um quadro dentro do outro fazia perguntar duas vezes.
      estado = await chamar('POST', '/api/alarms/delete', { id: a.id });
      desenharLista(); mostrar($('statusAlarmes'), 'Alarme apagado');
      if (edicao && edicao.id === a.id) fecharEditor();   // salvar um alarme que não existe mais só dava erro
    });
  }

  $('btnNovoAlarme').addEventListener('click', () => abrirEditor(null));
  $('almCancelar').addEventListener('click', fecharEditor);
  $('editorAlarme').addEventListener('submit', (ev) => {
    ev.preventDefault();
    const horario = ($('almHora').value || '').trim();
    if (!horario) return mostrar($('statusAlarmeForm'), 'Escolha a hora.');
    const payload = {
      id: edicao ? edicao.id : 0,
      horario,
      dias: lerDias(),
      nome: ($('almNome').value || '').trim(),
      ativo: edicao ? !!edicao.ativo : true,
      som: Number($('almSom').value),
      rampa: Number($('almRampa').value),
      bomDia: $('almBomDia').checked,
      cena: $('almCena').value || '',
    };
    salvar(payload, null);
  });

  montarChips();
  document.addEventListener('aba', (ev) => { if (ev.detail === 'casa') carregar(); });
})();
