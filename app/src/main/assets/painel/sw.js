// Service worker do painel (só existe em https: ui.js registra quando a página é contexto seguro).
// 1) App instalável: o navegador pede um service worker para oferecer "Instalar app".
// 2) Tela "A TV não respondeu" (offline.html) quando o app abre e a TV está fora do ar, no lugar do erro do navegador.
// 3) Avisos da TV no celular (Web Push, 12/11/2026): só recebe o push e mostra a notificação.
// Nada do painel fica guardado além da tela de fora do ar (e a tradução dela): dados e páginas sempre vêm da TV (Cache-Control no-store).
const CACHE = 'sofaly-fora-do-ar-5';   // 4: ícones novos (logo Sofaly, 19/11/2026); 5: i18n.js (fora do ar na língua do aparelho)
const FORA_DO_AR = ['/offline.html', '/i18n.js', '/style.css', '/icone-192.png', '/manrope-400.woff2', '/manrope-600.woff2', '/nunito.woff2'];

self.addEventListener('install', (ev) => {
  ev.waitUntil(caches.open(CACHE).then((c) => c.addAll(FORA_DO_AR)).then(() => self.skipWaiting()));
});

self.addEventListener('activate', (ev) => {
  ev.waitUntil(caches.keys()
    .then((nomes) => Promise.all(nomes.filter((n) => n !== CACHE).map((n) => caches.delete(n))))
    .then(() => self.clients.claim()));
});

self.addEventListener('fetch', (ev) => {
  const req = ev.request;
  if (req.method !== 'GET') return;
  if (req.mode === 'navigate') {
    // Página: sempre da TV; sem rede, a tela de fora do ar.
    ev.respondWith(fetch(req).catch(() => caches.match('/offline.html')));
    return;
  }
  // A tela de fora do ar precisa do CSS, da fonte e do ícone mesmo sem a TV: da rede primeiro, do cache se falhar.
  const url = new URL(req.url);
  if (url.origin === location.origin && FORA_DO_AR.includes(url.pathname)) {
    ev.respondWith(fetch(req).catch(() => caches.match(url.pathname)));
    return;
  }
  // A língua do aparelho (i18n-<l>.js, 24/11/2026): guardada quando vem da TV, para a tela de fora do ar sair traduzida.
  // Só a língua que este aparelho usa (um arquivo); as outras 13 nunca são baixadas.
  if (url.origin === location.origin && /^\/i18n-[a-z]{2}\.js$/.test(url.pathname)) {
    ev.respondWith(fetch(req).then((r) => {
      if (r.ok) { const c = r.clone(); caches.open(CACHE).then((k) => k.put(url.pathname, c)); }
      return r;
    }).catch(() => caches.match(url.pathname)));
  }
});

// Ideia 38 (14/11/2026): o toque abre o painel na aba que resolve o aviso, não na página inicial.
// Tipos de Avisos.kt -> aba do painel. Tipo desconhecido (TV mais nova que este painel) abre o início.
const ABA_DO_AVISO = {
  LEMBRETE: 'controle', AJUDA: 'controle', PRESENCA: 'controle', TV_MADRUGADA: 'controle', ALARME_PERDIDO: 'controle',
  ALARME_TOCOU: 'controle',
  CHUVA: 'controle', ERRO_NOVO: 'sistema', DESEMPENHO: 'sistema', ARMAZENAMENTO: 'sistema', INTERNET_VOLTOU: 'avancado',
  VERSAO_NOVA: 'inicio', DIGITAR: 'controle',   // ideia 57: "Digitar na TV" abre o Controle
  SOFY: 'sofy',   // Brainstorm 26/11 item 4: o grave da Sofy abre a aba dela
  CERTIFICADO: 'remoto',   // item 18: o cartão do certificado fica em Acesso remoto
  // Cuidar de longe: o pedido de ajuda (AJUDA, acima) abre o Controle com a foto; os outros, o cartão de configuração.
  LEMBRETE_CUIDAR: 'familia', TV_NAO_LIGOU: 'controle', CUIDAR: 'familia',   // painel v3: páginas = abas da TV
};

// A TV cifra o aviso (Web Push, RFC 8291) com a chave deste navegador; o serviço de push do Google só vê bytes.
// Toque na notificação: abre o painel na aba certa (ou foca a aba do navegador, se já estiver aberta, e troca a aba).
self.addEventListener('push', (ev) => {
  let d = {};
  try { d = ev.data ? ev.data.json() : {}; } catch (_) { d = { titulo: 'TV', texto: ev.data ? ev.data.text() : '' }; }
  const titulo = (d.tv ? d.tv + ': ' : '') + (d.titulo || 'Aviso da TV');
  ev.waitUntil(self.registration.showNotification(titulo, {
    body: d.texto || '',
    icon: '/icone-192.png',
    badge: '/icone-192.png',
    // O mesmo tipo troca a notificação anterior em vez de empilhar; com marca (um lembrete), cada um fica.
    tag: (d.tipo || 'tv') + (d.marca ? '|' + d.marca : ''),
    renotify: true,
    data: { aba: ABA_DO_AVISO[d.tipo] || 'inicio' },
  }));
});

self.addEventListener('notificationclick', (ev) => {
  ev.notification.close();
  const aba = (ev.notification.data && ev.notification.data.aba) || 'inicio';
  ev.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((abas) => {
    for (const a of abas) if ('focus' in a) { a.postMessage({ aba }); return a.focus(); }   // app.js troca a aba
    return self.clients.openWindow('/#' + aba);
  }));
});
