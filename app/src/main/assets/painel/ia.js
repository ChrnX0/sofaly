// Aba "Conectar uma IA" (10/11/2026): endereço do MCP, QR e o passo a passo de cada app de IA.
// Arquivo separado de propósito (o app.js e a navegação estão sendo refeitos por outra frente): usa só o $ e o
// chamar() globais do app.js e mostra/esconde a própria aba ao clicar nos botões de aba.
(function () {
  const CLIENTES = [
    { nome: 'Claude (claude.ai, app do celular ou do PC)', passos: [
      'Configurações › Conectores › Adicionar conector personalizado.',
      'Nome: TV. URL: cole o endereço. Salvar e Conectar.',
      'Na tela da TV, entre com o PIN deste painel. Pronto: peça "abre o YouTube na TV".'] },
    { nome: 'ChatGPT', passos: [
      'Configurações › Aplicativos e conectores › Avançado › ligue o Modo desenvolvedor.',
      'Criar conector: URL do servidor MCP = o endereço; autenticação OAuth.',
      'Entre com o PIN. Na conversa, escolha o conector TV no botão +.'] },
    { nome: 'Claude Code (terminal)', passos: ['Rode o comando abaixo e depois /mcp para fazer o login.'],
      comando: e => 'claude mcp add --transport http tv ' + e },
    { nome: 'Codex (terminal)', passos: ['Rode o comando abaixo; o login abre no navegador.'],
      comando: e => 'codex mcp add tv --url ' + e + ' && codex mcp login tv' },
    { nome: 'Cursor, VS Code e outros editores', passos: ['Cole no arquivo de servidores MCP (mcp.json) e entre com o PIN quando pedir.'],
      comando: e => JSON.stringify({ mcpServers: { tv: { url: e } } }, null, 2) },
    { nome: 'Perplexity, Grok, Antigravity', passos: [
      'Procure "Conectores" ou "MCP" nas configurações, adicione um servidor remoto com o endereço e entre com o PIN.'] },
  ];
  const EXEMPLOS = [
    '"O que está passando na TV?" (precisa de "Ver a tela pelo Claude" ligado em Configurações › Casa e celular)',
    '"Coloca o último episódio de Round 6 na Netflix."',
    '"Manda um recado na TV: o jantar está pronto."',
    '"Cria um despertador às 6:30 nos dias úteis."',
    '"Instala este app: https://..." e "Atualiza o Sofaly."',
    '"Faz um checkup da TV e da internet."',
    '"Põe a TV para dormir." / "Aumenta o volume."',
  ];

  let endereco = '';
  function el(tag, txt, cls) { const e = document.createElement(tag); if (txt) e.textContent = txt; if (cls) e.className = cls; return e; }

  async function copiar(texto, botao) {
    let copiou = true;
    try { await navigator.clipboard.writeText(texto); }
    catch (_) {   // HTTP sem HTTPS: o navegador pode bloquear o clipboard; cai no jeito antigo
      const t = el('textarea'); t.value = texto; document.body.appendChild(t); t.select();
      try { copiou = document.execCommand('copy'); } catch (_) { copiou = false; }
      t.remove();
    }
    // Antes o botão dizia "Copiado!" mesmo quando o navegador recusou as duas formas.
    if (!copiou) { aviso('Não deu para copiar: selecione o link e copie.', 'erro'); return; }
    if (botao.dataset.antes) return;   // segundo toque: guardaria "Copiado!" como o nome do botão, para sempre
    botao.dataset.antes = botao.textContent; botao.textContent = 'Copiado!';
    setTimeout(() => { botao.textContent = botao.dataset.antes; delete botao.dataset.antes; }, 1500);
  }

  function desenharClientes() {
    const caixa = $('iaClientes'); caixa.textContent = '';
    for (const c of CLIENTES) {
      const d = el('details'); const sum = el('summary', c.nome); sum.id = 'ia-cliente-' + CLIENTES.indexOf(c); d.appendChild(sum);
      const ol = el('ol', '', 'aviso-curto'); for (const p of c.passos) ol.appendChild(el('li', p)); d.appendChild(ol);
      if (c.comando) {
        const texto = c.comando(endereco || 'https://<endereço da TV>/mcp');
        d.appendChild(el('pre', texto));
        const b = el('button', 'Copiar', 'botao-secundario'); b.type = 'button'; b.onclick = () => copiar(texto, b);
        b.id = sum.id + '-copiar'; b.setAttribute('aria-labelledby', b.id + ' ' + sum.id);   // leitor de tela: copiar o comando de qual cliente
        d.appendChild(b);
      }
      caixa.appendChild(d);
    }
  }

  async function carregar() {
    try {
      const r = await chamar('GET', '/api/mcp');
      endereco = r.endereco || '';
      $('iaEstado').textContent = !r.ligado ? 'O acesso pela internet está desligado: ligue em Acesso remoto › Claude pela internet (MCP).'
        : endereco ? 'Ligado. Este é o endereço da sua TV:' : 'Ligado, esperando o Tailscale criar o endereço (veja Acesso remoto › Claude pela internet (MCP)).';
      $('iaEndereco').textContent = endereco;
      $('iaCopiar').hidden = !endereco;
      $('iaQr').hidden = !endereco;
      if (endereco) $('iaQr').src = '/api/mcp/qr-endereco?t=' + Date.now();
    } catch (e) { $('iaEstado').textContent = textoErro(e); }
    desenharClientes();
  }

  // Ideia 61: domínios de clientes de IA liberados pelo dono (o login MCP aceita o redirect https deles).
  let hosts = null;   // null = ainda não leu (a gravação manda a lista INTEIRA: sem ler, apagaria os que já estão lá)
  function desenharHosts() {
    novoPedido('hostsIa');   // uma leitura velha que ainda está no ar não volta por cima desta
    const ul = $('iaHosts'); ul.replaceChildren();
    for (const h of hosts) {
      const li = el('li', h + ' ');
      const b = el('button', 'Tirar', 'botao-secundario'); b.type = 'button';
      b.onclick = () => salvarHosts(hosts.filter((x) => x !== h));
      li.appendChild(b); ul.appendChild(li);
    }
  }
  async function carregarHosts() {
    const vale = novoPedido('hostsIa');
    try { const r = await chamar('GET', '/api/extras/mcp/hosts'); if (vale()) { hosts = r.hosts; desenharHosts(); } return !!hosts; }
    catch (e) { mostrar($('iaHostsStatus'), textoErro(e)); return false; }
  }
  async function salvarHosts(nova) {
    try {
      const r = await confirmar('Apps de IA liberados', nova.length ? nova.join(', ') : 'Nenhum domínio extra', 'Salvar',
        () => chamar('POST', '/api/extras/mcp/hosts', { hosts: nova }));
      if (r) { hosts = r.hosts; desenharHosts(); mostrar($('iaHostsStatus'), 'Salvo.'); $('iaHostNovo').value = ''; }
    } catch (e) { mostrar($('iaHostsStatus'), textoErro(e)); }
  }

  function iniciar() {
    if (!$('iaCopiar')) return;
    $('iaHostAdicionar').onclick = async () => {
      const h = $('iaHostNovo').value.trim().toLowerCase().replace(/^https?:\/\//, '').replace(/\/.*$/, '');
      if (!h || (!hosts && !await carregarHosts())) return;
      if (!hosts.includes(h)) salvarHosts(hosts.concat(h));
    };
    const ul = $('iaExemplos'); for (const x of EXEMPLOS) ul.appendChild(el('li', x));
    $('iaCopiar').onclick = () => copiar(endereco, $('iaCopiar'));
    // Mostrar/esconder a aba é com o mudarAba do app.js (vale para a barra, a tela "Mais" e o #ia no endereço);
    // aqui só carrega o conteúdo quando ela abre.
    document.addEventListener('aba', (e) => { if (e.detail === 'ia') { carregar(); carregarHosts(); } });
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', iniciar); else iniciar();
})();

// Caixa de comando sem IA (ideia 10), no Início: a frase vai para POST /api/extras/comando (CaixaComandoTv.kt), que a
// troca por UMA ação do catálogo fechado. A resposta (o que entendeu, ou "não entendi" com exemplos) vem no idioma da TV.
(function () {
  function iniciar() {
    const form = $('formComando');
    if (!form) return;
    form.addEventListener('submit', async (ev) => {
      ev.preventDefault();
      const campo = $('campoComando');
      const frase = campo.value.trim();
      const lista = $('exemplosComando');
      lista.replaceChildren(); lista.hidden = true;
      if (!frase) return;
      try {
        const r = await chamar('POST', '/api/extras/comando', { frase });
        mostrar($('statusComando'), r.texto || '');
        if (r.entendeu && campo.value.trim() === frase) campo.value = '';   // o que foi digitado durante o envio fica
        for (const x of (r.exemplos || [])) {
          const li = document.createElement('li');
          li.textContent = x;   // texto sempre por textContent
          lista.appendChild(li);
        }
        lista.hidden = !(r.exemplos && r.exemplos.length);
      } catch (err) { mostrar($('statusComando'), textoErro(err)); }
    });
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', iniciar); else iniciar();
})();
