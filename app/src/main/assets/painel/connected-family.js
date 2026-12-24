// Família conectada (link para parentes mandarem fotos e recados, recados em vídeo e TVs da família).
// Rotas em /api/family-link (PanelConnectedFamily.kt), as mesmas regras de FamiliaConectadaActivity e RecadoVideoActivity.
// Usa as globais do app.js: $, chamar, mostrar, confirmar, PrecisaPin, textoErro, tamanhoLegivel. Texto da TV entra por textContent.
'use strict';

(function () {
  const fam = (metodo, rota, corpo) => chamar(metodo, '/api/family-link' + rota, corpo);
  let atual = null;

  async function comPin(fazer) {
    try { return await fazer(); } catch (e) {
      if (!(e instanceof PrecisaPin)) throw e;
      let r = null;
      const ok = await confirmar('Família conectada', 'Digite o PIN do painel para continuar.', 'Continuar', async () => { r = await fazer(); }, false);
      return ok ? r : null;
    }
  }

  const el = (tag, cls, texto) => { const n = document.createElement(tag); if (cls) n.className = cls; if (texto != null) n.textContent = texto; return n; };

  function rotuloValidade(dias) {
    if (dias === 7) return '7 dias';
    if (dias === 30) return '30 dias';
    return 'Sem limite';
  }

  async function copiar(texto, botao) {
    let ok = true;
    try { await navigator.clipboard.writeText(texto); } catch (_) {
      const t = el('textarea'); t.value = texto; document.body.appendChild(t); t.select();
      try { ok = document.execCommand('copy'); } catch (_) { ok = false; }
      t.remove();
    }
    if (!ok) { mostrar($('statusFamiliaConectada'), 'Não deu para copiar: selecione o link e copie.'); return; }
    if (botao.dataset.antes) return;   // segundo toque: guardaria "Copiado!" como o nome do botão, para sempre
    botao.dataset.antes = botao.textContent;
    botao.textContent = 'Copiado!';
    setTimeout(() => { botao.textContent = botao.dataset.antes; delete botao.dataset.antes; }, 1500);
  }

  function desenharValidade(e) {
    const caixa = $('famcValidade');
    caixa.textContent = '';
    const opcoes = Array.isArray(e.expiryOptions) && e.expiryOptions.length ? e.expiryOptions : [0, 7, 30];
    const atualDias = typeof e.expiryDays === 'number' ? e.expiryDays : 0;
    for (const dias of opcoes) {
      const b = el('button', 'chip-indice', rotuloValidade(dias));
      b.type = 'button';
      const ativo = atualDias === dias;
      b.classList.toggle('atual', ativo);
      b.setAttribute('aria-pressed', String(ativo));
      b.addEventListener('click', async () => {
        try {
          const r = await comPin(() => fam('POST', '/expiry', { days: dias }));
          if (r) { desenhar(r); mostrar($('statusFamiliaConectada'), 'Validade salva.'); }
        } catch (err) { mostrar($('statusFamiliaConectada'), textoErro(err)); }
      });
      caixa.appendChild(b);
    }
  }

  function linhaVideo(v) {
    const li = el('div', 'linha-registro famc-video');
    const info = el('div', 'famc-video-info');
    const topo = el('div', 'famc-video-topo');
    if (!v.seen) topo.appendChild(el('span', 'selo', 'Novo'));
    topo.appendChild(el('strong', '', v.from || ''));
    info.appendChild(topo);
    if (v.text) info.appendChild(el('span', 'famc-video-texto', v.text));
    const meta = [];
    if (v.when) meta.push(new Date(v.when).toLocaleString([], { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }));
    if (v.bytes) meta.push(tamanhoLegivel(v.bytes));
    if (meta.length) info.appendChild(el('span', 'quando', meta.join(' · ')));
    li.appendChild(info);

    const acoes = el('div', 'acoes');
    const abrir = el('button', 'botao-secundario', 'Abrir na TV'); abrir.type = 'button';
    abrir.addEventListener('click', async () => {
      try {
        const r = await fam('POST', '/videos/play', { file: v.file });
        desenhar(r);
        mostrar($('statusFamiliaConectada'), 'Aberto na TV.');
      } catch (err) { mostrar($('statusFamiliaConectada'), textoErro(err)); }
    });
    const apagar = el('button', 'botao-perigo', 'Apagar'); apagar.type = 'button';
    apagar.addEventListener('click', async () => {
      try {
        const ok = await confirmar('Apagar este vídeo?', 'O vídeo sai da TV e não dá para recuperar.', 'Apagar',
          async () => { desenhar(await fam('POST', '/videos/delete', { file: v.file })); });
        if (ok) mostrar($('statusFamiliaConectada'), 'Vídeo apagado.');
      } catch (err) { mostrar($('statusFamiliaConectada'), textoErro(err)); }
    });
    acoes.append(abrir, apagar);
    li.appendChild(acoes);
    return li;
  }

  function desenhar(e) {
    if (!e || typeof e !== 'object') return;
    novoPedido('familiaConectada');   // uma leitura velha que ainda está no ar não volta por cima desta
    atual = e;
    const ligado = !!e.on;
    const link = e.link || '';
    const semPlano = e.plan === false && !ligado;

    $('famcSemPlano').hidden = !semPlano;
    $('famcEstado').textContent = !ligado ? 'Link desligado.'
      : link ? 'Link ligado. Mande este endereço ou QR para a família.'
        : 'Link ligado, mas falta ligar o acesso pela internet (Tailscale) em Acesso remoto.';

    $('btnFamcLigar').hidden = ligado || semPlano;
    $('famcCaixaLink').hidden = !ligado;
    $('famcLink').textContent = link;
    $('famcLink').hidden = !link;
    $('btnFamcCopiar').hidden = !link;
    const qr = $('famcQr');
    qr.hidden = !link;
    if (link) qr.src = '/api/family-link/qr?t=' + Date.now();

    desenharValidade(e);

    $('famcAceitarVideos').checked = !!e.acceptVideos;
    $('famcAceitarVideos').disabled = e.videoPlan === false && !e.acceptVideos;
    $('famcTvs').checked = !!e.tvs;
    $('famcTvs').disabled = e.tvsPlan === false && !e.tvs;

    const videos = Array.isArray(e.videos) ? e.videos : [];
    const lista = $('listaFamcVideos');
    lista.textContent = '';
    videos.forEach((v) => lista.appendChild(linhaVideo(v)));
    $('famcVideosVazio').hidden = videos.length > 0;
  }

  async function carregar() {
    const vale = novoPedido('familiaConectada');
    try {
      const r = await fam('GET', '');
      if (!vale()) return;
      desenhar(r);
      mostrar($('statusFamiliaConectada'), '');
    } catch (err) { if (vale()) mostrar($('statusFamiliaConectada'), textoErro(err)); }
  }

  function iniciar() {
    if (!$('cartaoFamiliaConectada')) return;
    $('btnFamcLigar').addEventListener('click', async () => {
      try {
        const r = await comPin(() => fam('POST', '/toggle', { on: true }));
        if (r) { desenhar(r); mostrar($('statusFamiliaConectada'), 'Link ligado.'); }
      } catch (err) { mostrar($('statusFamiliaConectada'), textoErro(err)); }
    });
    $('btnFamcCopiar').addEventListener('click', () => { if (atual && atual.link) copiar(atual.link, $('btnFamcCopiar')); });
    $('btnFamcTrocar').addEventListener('click', async () => {
      try {
        const ok = await confirmar('Trocar o link da família?',
          'O link antigo deixa de funcionar na hora. Quem já tinha precisa receber o novo.', 'Trocar link',
          async () => { desenhar(await fam('POST', '/rotate')); });
        if (ok) mostrar($('statusFamiliaConectada'), 'Link trocado.');
      } catch (err) { mostrar($('statusFamiliaConectada'), textoErro(err)); }
    });
    $('btnFamcDesligar').addEventListener('click', async () => {
      try {
        const ok = await confirmar('Desligar o link da família?',
          'Ninguém com o link atual consegue mais mandar fotos ou recados para esta TV.', 'Desligar link',
          async () => { desenhar(await fam('POST', '/toggle', { on: false })); });
        if (ok) mostrar($('statusFamiliaConectada'), 'Link desligado.');
      } catch (err) { mostrar($('statusFamiliaConectada'), textoErro(err)); }
    });
    $('famcAceitarVideos').addEventListener('change', async (ev) => {
      const cb = ev.target;
      const querer = cb.checked;
      try {
        const r = await comPin(() => fam('POST', '/videos', { accept: querer }));
        if (r) { desenhar(r); mostrar($('statusFamiliaConectada'), 'Salvo.'); }
        else cb.checked = !querer;
      } catch (err) { cb.checked = !querer; mostrar($('statusFamiliaConectada'), textoErro(err)); }
    });
    $('famcTvs').addEventListener('change', async (ev) => {
      const cb = ev.target;
      const querer = cb.checked;
      try {
        const r = await comPin(() => fam('POST', '/tvs', { on: querer }));
        if (r) { desenhar(r); mostrar($('statusFamiliaConectada'), 'Salvo.'); }
        else cb.checked = !querer;
      } catch (err) { cb.checked = !querer; mostrar($('statusFamiliaConectada'), textoErro(err)); }
    });
    document.addEventListener('aba', (ev) => { if (ev.detail === 'familia') carregar(); });
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', iniciar); else iniciar();
})();
