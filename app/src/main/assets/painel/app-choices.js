// Listas de apps da TV (os 5 modos da AppsEscolhaActivity: tela inicial, modo visita, Jogar, modo hóspede e delegar dono).
// Rotas /api/app-choices e /api/app-choices/toggle (PanelAppChoices.kt).
// Usa as globais do app.js: $, chamar, mostrar, confirmar, PrecisaPin, textoErro. Texto da TV entra por textContent.
'use strict';

(function () {
  const MODOS = [
    {
      id: 'hidden',
      rotulo: 'Tela inicial',
      desc: 'Quais apps ficam escondidos na tela inicial. Os escondidos vêm primeiro.',
      marcado: 'Escondido',
      livre: 'Na tela inicial',
      acaoMarcar: 'Esconder da tela inicial',
      acaoDesmarcar: 'Mostrar na tela inicial',
    },
    {
      id: 'visit',
      rotulo: 'Modo visita',
      desc: 'Apps que somem enquanto o modo visita está ligado.',
      marcado: 'Some na visita',
      livre: 'Fica',
      acaoMarcar: 'Esconder na visita',
      acaoDesmarcar: 'Deixar na visita',
    },
    {
      id: 'games',
      rotulo: 'Jogar',
      desc: 'Quais apps moram na área Jogar em vez de Apps. Os de Jogar vêm primeiro.',
      marcado: 'Em Jogar',
      livre: 'Em Apps',
      acaoMarcar: 'Colocar em Jogar',
      acaoDesmarcar: 'Voltar para Apps',
    },
    {
      id: 'guest',
      rotulo: 'Modo hóspede',
      desc: 'Apps cujos dados são limpos ao encerrar a estadia. Apps protegidos do sistema ficam de fora.',
      marcado: 'Limpo na saída',
      livre: 'Fica',
      acaoMarcar: 'Limpar na saída',
      acaoDesmarcar: 'Manter na saída',
    },
    {
      id: 'delegate',
      rotulo: 'Delegar dono',
      desc: 'Passa escopos oficiais de gestão de apps do Device Owner a um app de confiança. Os delegados vêm primeiro.',
      marcado: 'Delegado',
      livre: 'Não delegado',
      acaoMarcar: 'Delegar',
      acaoDesmarcar: 'Revogar',
    },
  ];

  let modoAtual = 'hidden';
  let estadoAtual = { mode: 'hidden', delegateAvailable: false, apps: [] };

  const el = (tag, cls, texto) => {
    const n = document.createElement(tag);
    if (cls) n.className = cls;
    if (texto != null) n.textContent = texto;
    return n;
  };

  function metaModo(id) {
    return MODOS.find((m) => m.id === id) || MODOS[0];
  }

  async function comPin(fazer) {
    try { return await fazer(); } catch (e) {
      if (!(e instanceof PrecisaPin)) throw e;
      let r = null;
      const ok = await confirmar('Listas de apps da TV', 'Digite o PIN do painel para continuar.', 'Continuar', async () => { r = await fazer(); }, false);
      return ok ? r : null;
    }
  }

  function desenharModos() {
    const caixa = $('appcModos');
    if (!caixa) return;
    caixa.textContent = '';
    for (const m of MODOS) {
      const b = el('button', 'chip-indice', m.rotulo);
      b.type = 'button';
      const ativo = m.id === modoAtual;
      b.classList.toggle('atual', ativo);
      b.setAttribute('aria-pressed', String(ativo));
      b.addEventListener('click', () => {
        if (modoAtual === m.id) return;
        modoAtual = m.id;
        // A lista na tela é a do modo anterior: some já, senão o botão dela marcava o app no modo novo.
        estadoAtual = { mode: m.id, delegateAvailable: true, apps: [] };
        $('listaAppc').textContent = '';
        $('appcDesc').textContent = m.desc;
        desenharModos();
        carregar();
      });
      caixa.appendChild(b);
    }
  }

  async function alternar(app, botao) {
    const status = $('statusAppc');
    const modo = modoAtual;
    botao.disabled = true;   // a rota inverte a marca: dois toques desfaziam o primeiro
    try {
      let r = null;
      if (modo === 'delegate' && !app.marked) {
        const ok = await confirmar(
          'Delegar escopos do Device Owner?',
          'Este app passa a poder gerir outros apps na TV. Você pode revogar quando quiser.',
          'Delegar',
          async () => { r = await chamar('POST', '/api/app-choices/toggle', { mode: modo, pkg: app.pkg, marked: !app.marked }); }
        );
        if (!ok) return;
      } else if (modo === 'delegate' && app.marked) {
        r = await chamar('POST', '/api/app-choices/toggle', { mode: modo, pkg: app.pkg, marked: !app.marked });
      } else {
        r = await comPin(() => chamar('POST', '/api/app-choices/toggle', { mode: modo, pkg: app.pkg, marked: !app.marked }));
      }
      if (!r || modo !== modoAtual) return;
      novoPedido('listaApps5');   // a resposta de uma leitura mais velha não volta por cima desta
      estadoAtual = r;
      desenharLista();
      mostrar(status, 'Lista atualizada.');
    } catch (err) {
      mostrar(status, textoErro(err));
    } finally { botao.disabled = false; }
  }

  function desenharLista() {
    const meta = metaModo(modoAtual);
    const desc = $('appcDesc');
    const lista = $('listaAppc');
    const status = $('statusAppc');
    const busca = $('appcBusca');
    if (!desc || !lista) return;

    desc.textContent = meta.desc;
    lista.textContent = '';

    const semDono = modoAtual === 'delegate' && estadoAtual && estadoAtual.delegateAvailable === false;
    if (semDono) {
      mostrar(status, 'Esta TV não tem a Sofaly como Device Owner, então não há o que delegar.');
    }

    const termo = (busca && busca.value || '').trim().toLowerCase();
    const todos = Array.isArray(estadoAtual && estadoAtual.apps) ? estadoAtual.apps : [];
    const filtrados = termo
      ? todos.filter((a) => (a.name || '').toLowerCase().includes(termo) || (a.pkg || '').toLowerCase().includes(termo))
      : todos;

    if (!filtrados.length) {
      lista.appendChild(el('p', 'aviso-curto', 'Nenhum app nesta lista.'));
      return;
    }

    for (const a of filtrados) {
      const linha = el('div', 'linha-registro appc-linha');
      const info = el('div', 'appc-info');
      info.appendChild(el('span', 'appc-nome', a.name || a.pkg || ''));
      const est = el('div', 'appc-estado-linha');
      if (a.marked) est.appendChild(el('span', 'selo', meta.marcado));
      else est.appendChild(el('span', 'appc-estado-texto', meta.livre));
      info.appendChild(est);
      linha.appendChild(info);

      if (!semDono) {
        const b = el('button', 'botao-secundario', a.marked ? meta.acaoDesmarcar : meta.acaoMarcar);
        b.type = 'button';
        b.addEventListener('click', () => alternar(a, b));
        linha.appendChild(b);
      }
      lista.appendChild(linha);
    }
  }

  async function carregar() {
    const status = $('statusAppc');
    const atual = novoPedido('listaApps5');
    if (status) status.hidden = true;
    try {
      const r = await chamar('GET', '/api/app-choices?mode=' + encodeURIComponent(modoAtual));
      if (!atual()) return;
      estadoAtual = (r && typeof r === 'object') ? r : { mode: modoAtual, delegateAvailable: false, apps: [] };
      desenharLista();
    } catch (err) {
      if (!atual()) return;
      mostrar(status, textoErro(err));
    }
  }

  desenharModos();
  const campoBusca = $('appcBusca');
  if (campoBusca) campoBusca.addEventListener('input', () => desenharLista());
  document.addEventListener('aba', (e) => {
    if (e.detail === 'apps') carregar();
  });
})();
