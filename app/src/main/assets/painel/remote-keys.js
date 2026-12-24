// Botões do controle remoto (remapeamento completo pelo painel web). Rota /api/remote-keys (PanelRemoteKeys.kt),
// seguindo as regras de RemapTeclas. Cartão na página "Casa e automações".
'use strict';

(function () {
  const GESTOS = [['toque', 'Toque'], ['segurar', 'Segurar'], ['duplo', 'Toque duplo'], ['triplo', 'Toque triplo']];
  let estado = { teclas: [], cenas: [], rotulosApps: {} };
  let apps = null;
  let teclaAtual = null;

  async function comPin(fazer) {
    try { return await fazer(); } catch (e) {
      if (!(e instanceof PrecisaPin)) throw e;
      let r = null;
      const ok = await confirmar('Botões do controle', 'Digite o PIN do painel para continuar.', 'Continuar', async () => { r = await fazer(); }, false);
      return ok ? r : null;
    }
  }

  const el = (tag, cls, texto) => {
    const n = document.createElement(tag);
    if (cls) n.className = cls;
    if (texto != null) n.textContent = texto;
    return n;
  };

  function rotuloAtalho(a) {
    if (!a) return 'Padrão';
    if (a.startsWith('app:')) {
      const pkg = a.slice(4);
      const daLista = (apps || []).find((x) => x.pacote === pkg);
      return (daLista && daLista.nome) || (estado.rotulosApps && estado.rotulosApps[pkg]) || pkg;
    }
    if (a.startsWith('cena:')) return a.slice(5);
    return a;
  }

  function gestosAtivos(t) {
    const g = (t && t.gestos) || {};
    return GESTOS.filter(([k]) => !!(g[k] && String(g[k]).trim()));
  }

  function linha(t, ativos) {
    const li = el('div', 'linha-registro rotina-linha');
    li.appendChild(el('strong', 'rotina-hora', t.nome));
    const info = el('div', 'rotina-info');
    ativos.forEach(([k, rotulo]) => {
      const row = el('span', 'rotina-acao');
      const v = String(t.gestos[k] || '');
      row.append(el('span', '', rotulo), ': ');
      if (v.startsWith('cena:')) {
        row.append(el('span', '', 'Cena'), ': ', el('span', 'rotina-alvo', rotuloAtalho(v)));
      } else {
        row.append(el('span', 'rotina-alvo', rotuloAtalho(v)));
      }
      info.appendChild(row);
    });
    info.appendChild(el('span', 'quando', t.soNaHome ? 'Vale só na tela inicial' : 'Vale em qualquer tela'));
    li.appendChild(info);

    const acoes = el('div', 'acoes');
    const ed = el('button', 'botao-secundario', 'Editar'); ed.type = 'button';
    ed.addEventListener('click', () => abrirEditor(t.codigo));
    acoes.appendChild(ed);
    li.appendChild(acoes);
    return li;
  }

  function desenhar() {
    novoPedido('botoesControle');   // uma leitura velha que ainda está no ar não volta por cima desta
    const teclas = Array.isArray((estado || {}).teclas) ? estado.teclas : [];
    const sel = $('tecBotaoSelect');
    const valorAntes = sel.value;
    sel.textContent = '';
    teclas.forEach((t) => {
      const o = el('option', '', t.nome);
      o.value = String(t.codigo);
      if (String(t.codigo) === valorAntes) o.selected = true;
      sel.appendChild(o);
    });
    $('btnConfigurarTecla').disabled = teclas.length === 0;

    const l = $('listaBotoesControle');
    l.textContent = '';
    const configuradas = [];
    teclas.forEach((t) => {
      const at = gestosAtivos(t);
      if (at.length > 0) configuradas.push([t, at]);
    });
    configuradas.forEach(([t, at]) => l.appendChild(linha(t, at)));
    $('botoesControleVazio').hidden = configuradas.length > 0;
  }

  async function carregar() {
    const vale = novoPedido('botoesControle');
    try {
      const r = await chamar('GET', '/api/remote-keys');
      if (!vale()) return;
      estado = r && typeof r === 'object' ? r : { teclas: [], cenas: [], rotulosApps: {} };
      desenhar();
      mostrar($('statusBotoesControle'), '');
    } catch (e) { if (vale()) mostrar($('statusBotoesControle'), textoErro(e)); }
  }

  async function carregarApps() {
    if (apps) return apps;
    try {
      const r = await chamar('GET', '/api/apps');
      apps = (Array.isArray((r || {}).apps) ? r.apps : []).filter((a) => a.abrivel && !a.oculto)
        .sort((a, b) => (a.nome || '').localeCompare(b.nome || ''));
    } catch (e) { return []; }   // falhou: não guarda a lista vazia, a próxima abertura pergunta de novo
    return apps;
  }

  function preencherSelectGesto(sel, listaApps, valor) {
    sel.textContent = '';
    const padrao = el('option', '', 'Padrão'); padrao.value = '';
    sel.appendChild(padrao);

    if (listaApps.length) {
      const grpApps = el('optgroup'); grpApps.label = 'App';
      listaApps.forEach((a) => {
        const v = 'app:' + a.pacote;
        const o = el('option', '', a.nome || a.pacote); o.value = v;
        grpApps.appendChild(o);
      });
      sel.appendChild(grpApps);
    }
    const listaCenas = Array.isArray((estado || {}).cenas) ? estado.cenas : [];
    if (listaCenas.length) {
      const grpCenas = el('optgroup'); grpCenas.label = 'Cena';
      listaCenas.forEach((nomeCena) => {
        const v = 'cena:' + nomeCena;
        const o = el('option', '', nomeCena); o.value = v;
        grpCenas.appendChild(o);
      });
      sel.appendChild(grpCenas);
    }
    if (valor && ![...sel.options].some((o) => o.value === valor)) {
      const extra = el('option', '', rotuloAtalho(valor)); extra.value = valor;
      sel.appendChild(extra);
    }
    sel.value = valor || '';
  }

  async function abrirEditor(codigo) {
    const teclas = Array.isArray((estado || {}).teclas) ? estado.teclas : [];
    const t = teclas.find((x) => Number(x.codigo) === Number(codigo));
    if (!t) return;
    const atual = novoPedido('editorTecla');
    // Só troca de botão com os campos dele já prontos: antes, Salvar durante a carga gravava os gestos de um no outro.
    const listaApps = await carregarApps();
    if (!atual()) return;
    teclaAtual = t.codigo;
    $('tecBotaoSelect').value = String(t.codigo);
    mostrar($('statusBotaoForm'), '');
    const esc = $('tecEscopo');
    esc.textContent = '';
    esc.append(el('span', '', t.nome), ' — ', el('span', '', t.soNaHome ? 'Vale só na tela inicial' : 'Vale em qualquer tela'));
    const g = t.gestos || {};
    preencherSelectGesto($('tecToque'), listaApps, g.toque || '');
    preencherSelectGesto($('tecSegurar'), listaApps, g.segurar || '');
    preencherSelectGesto($('tecDuplo'), listaApps, g.duplo || '');
    preencherSelectGesto($('tecTriplo'), listaApps, g.triplo || '');
    $('editorBotaoControle').hidden = false;
    $('tecToque').focus();
  }

  function fecharEditor() {
    novoPedido('editorTecla');
    teclaAtual = null;
    $('editorBotaoControle').hidden = true;
  }

  async function salvarGestos(codigo, gestos, msgOk) {
    try {
      const res = await comPin(() => chamar('POST', '/api/remote-keys', { tecla: codigo, gestos }));
      if (!res) return;
      estado = res;
      desenhar();
      fecharEditor();
      mostrar($('statusBotoesControle'), msgOk);
    } catch (e) {
      mostrar(teclaAtual != null ? $('statusBotaoForm') : $('statusBotoesControle'), textoErro(e));
    }
  }

  $('btnConfigurarTecla').addEventListener('click', () => {
    const v = Number($('tecBotaoSelect').value);
    if (Number.isFinite(v)) abrirEditor(v);
  });
  $('tecCancelar').addEventListener('click', fecharEditor);
  $('tecLimpar').addEventListener('click', () => {
    if (teclaAtual == null) return;
    salvarGestos(teclaAtual, {}, 'Botão limpo');
  });
  $('editorBotaoControle').addEventListener('submit', (ev) => {
    ev.preventDefault();
    if (teclaAtual == null) return;
    const gestos = {
      toque: $('tecToque').value || '',
      segurar: $('tecSegurar').value || '',
      duplo: $('tecDuplo').value || '',
      triplo: $('tecTriplo').value || '',
    };
    salvarGestos(teclaAtual, gestos, 'Botão salvo');
  });

  document.addEventListener('aba', (ev) => { if (ev.detail === 'casa') carregar(); });
})();
