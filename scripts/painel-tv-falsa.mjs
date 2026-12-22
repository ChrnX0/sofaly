// A "TV de mentira": respostas de exemplo das rotas /api/* do painel, usadas pelos testes de navegador
// (painel-navegador.mjs e painel-medidas.mjs). Antes cada script tinha a sua cópia e quase tudo respondia {}:
// os cartões que só aparecem com dados (Armazenamento, Apps de escolha, Família conectada, Rotinas, Alarmes)
// ficavam vazios e ninguém conferia rótulo, foco ou ordem neles. Agora todos abrem com dados de exemplo.
// Formato de cada resposta = o que o .js do cartão lê (storage.js, app-choices.js, connected-family.js, rotinas.js, alarms.js).
const AGORA = 1795000000000;
export const RESPOSTAS = {
  '/api/estado': { logado: true, aparelho: 'TV de teste', naTela: 'Tela inicial' },
  // 12 apps com os três botões por linha: a TV de verdade tem 130+ e repete "Detalhes", "Esconder" e "Desinstalar" em cada um.
  // abrivel: a lista de apps do editor de Rotinas só usa apps abríveis.
  '/api/apps': { apps: Array.from({ length: 12 }, (_, i) => ({
    pacote: 'com.exemplo.app' + i, nome: 'App ' + (i + 1), oculto: false, sistema: false, abrivel: true, podeOcultar: true, podeDesinstalar: true })) },
  '/api/tvs': { tvs: [] },
  // Plugins: a vitrine leva o endereço da página do app; o mais comprido alargava a Tela inicial no celular (22/12/2026).
  '/api/plugins': { ok: true, pro: true, max: 5, fundos: [], icones: [], cartoes: [], botoes: [], textos: { titulo: 'Plugins', det: 'Plugins', fundos: 'Plugins', icones: 'Plugins', cartoes: 'Plugins', descobrir: 'Plugins', nenhumFundo: 'Plugins', nenhumIcone: 'Plugins', nenhumCartao: 'Plugins', emUso: 'Plugins', usarFundo: 'Plugins', parar: 'Plugins', usarIcones: 'Plugins', iconesDet: 'Plugins', ligado: 'Plugins', desligado: 'Plugins', instalado: 'Plugins', instalar: 'Plugins', instalando: 'Plugins', abrirPlay: 'Plugins', seguranca: 'Plugins', limite: 'Plugins', semCert: 'Plugins', botoes: 'Plugins', nenhumBotao: 'Plugins' },
    vitrine: [{ id: 'tvicons', nome: 'TV Icon Pack', tipo: 'Icons', descricao: 'Icons', instalado: false, acao: 'PAGINA',
      pagina: 'https://github.com/SicMundus86/ProjectivyIconPack/releases/latest' }] },
  '/api/addons': { addons: [] },
  '/api/extras/diario-tv': { itens: [], webhook: '', origens: [], ultimo: '', passos: [] },
  '/api/papeis': { convites: [{ id: 'ab12cd34', papel: 'convidado', criado: AGORA, vence: AGORA + 86400000 }, { id: 'ef56ab78', papel: 'familia', criado: AGORA, vence: null }] },
  // Armazenamento: um pendrive lento em modo comum e outro grande, para aparecerem recomendação, chips e os três botões.
  '/api/storage': { shell: true, livreTv: 3e9, totalTv: 8e9, tarefa: '', ultimo: null, pens: [
    { disco: 'disk:8,1', tamanho: 32e9, modo: 'COMUM', recomendado: 'MISTO', motivo: 'PEN_GRANDE', velocidade: 24.5, temComum: true, adotado: false, medindo: false },
    { disco: 'disk:8,17', tamanho: 16e9, modo: 'MISTO', recomendado: 'COMUM', motivo: 'PEN_LENTO', velocidade: 6.1, temComum: true, adotado: true, medindo: false },
  ] },
  // Apps de escolha (modo da tela inicial): um marcado, um livre.
  '/api/app-choices': { mode: 'hidden', delegateAvailable: true, apps: [
    { pkg: 'com.exemplo.app0', name: 'App 1', marked: true },
    { pkg: 'com.exemplo.app1', name: 'App 2', marked: false },
    { pkg: 'com.exemplo.app2', name: 'App 3', marked: false },
  ] },
  // Família conectada: link ligado, 2 vídeos (um novo), opções de validade.
  '/api/family-link': { on: true, plan: true, link: 'https://exemplo.invalid/f/abc', expiryOptions: [0, 7, 30], expiryDays: 7,
    acceptVideos: true, videoPlan: true, tvs: false, tvsPlan: true, videos: [
      { file: 'a.mp4', from: 'Vovó', text: 'Feliz aniversário', seen: false, when: AGORA, bytes: 5e6 },
      { file: 'b.mp4', from: 'Tio', text: '', seen: true, when: AGORA - 86400000, bytes: 12e6 },
    ] },
  // Rotinas: uma por ação principal (ligar, abrir app, desligar por ociosidade), uma pausada.
  '/api/routines': { rotinas: [
    { id: 1, hora: '07:00', dias: 0b0111110, acao: 'ligar', ativa: true, proxima: AGORA + 3600000 },
    { id: 2, hora: '19:30', dias: 0b1111111, acao: 'abrir', app: 'App 1', pacote: 'com.exemplo.app0', ativa: true, proxima: AGORA + 7200000 },
    { id: 3, hora: '23:00', dias: 0b1111111, acao: 'desligar', ocioso: 30, ativa: false },
  ], cenas: [] },
  // Alarmes: um com "Bom dia" e cena, um pausado.
  '/api/alarms': { alarmes: [
    { id: 1, hora: 6, minuto: 30, horario: '06:30', dias: 0b0111110, som: 0, nome: 'Trabalho', ativo: true, bomDia: true, cena: '', proxima: AGORA + 3600000 },
    { id: 2, hora: 9, minuto: 0, horario: '09:00', dias: 0b1000001, som: 0, nome: '', ativo: false, bomDia: false, cena: '' },
  ], cenas: [], rampas: [90, 120] },
  // Os cartões que faltavam (21/12/2026): memória da Sofy, agenda, cuidar, casas, bloqueio, observador e DNS.
  '/api/sofy/memory': { items: [{ id: 'use', count: 18 }, { id: 'network', count: 4 }, { id: 'people', count: 2 }, { id: 'home', count: 0 }, { id: 'rules', count: 0 }] },
  '/api/extras/agenda-familia': { max: 12, perfis: [{ conta: 'a', nome: 'Ana' }, { conta: 'b', nome: 'Beto' }],
    entradas: [{ conta: 'b', nome: 'Beto', dias: 62, min: 840 }, { conta: 'a', nome: 'Ana', dias: 127, min: 1200 }] },
  '/api/cuidar': { plano: true, consentido: false, falta: '', nome: 'Ana', tecla: 'VOLTAR', disponiveis: [{ id: 'c1', nome: 'Celular da Ana' }, { id: 'c2', nome: 'Celular do Beto' }],
    aparelhos: ['c1'], avisos: ['AJUDA', 'LEMBRETE'], prazo: 15, costume: 480, horaFixa: -1, amostras: 5, margem: 120, acender: true, ajudas: [],
    lembretes: [{ id: 1, hora: 20, minuto: 0, texto: 'Remédio' }, { id: 2, hora: -1, minuto: 0, texto: 'Regar as plantas', feito: false }],
    lembretesHoje: [{ id: 1, hora: '20:00', confirmado: AGORA }] },
  '/api/houses': { houses: [{ id: 'h1', name: 'Casa da vovó' }], pending: { kind: 'new', name: 'Casa da praia', numbers: '42 17' } },
  '/api/parental/categories': { vazio: false, categorias: [{ nome: 'Filmes', canais: 40, bloqueada: false }, { nome: 'Adultos', canais: 12, bloqueada: true }, { nome: 'Notícias', canais: 18, bloqueada: false }],
    infantis: [{ nome: 'Desenhos', tv: 10, filmes: 30, series: 8, marcada: true }, { nome: 'Esportes', tv: 20, filmes: 0, series: 0, marcada: false }] },
  '/api/observer': { now: [{ kind: 'SLOW_INTERNET', why: 'latência de 450 ms (limite 400)' }],
    signals: { MEMORY_AVAILABLE_MB: { value: 612 }, LATENCY_MS: { value: 450 }, WIFI_DBM: { value: -58 }, SLOW_FRAMES_PCT: { value: 3 }, DISK_FREE_MB: { value: 3100 } },
    log: [{ at: AGORA, kind: 'SLOW_INTERNET', why: 'latência de 450 ms (limite 400)' }, { at: AGORA - 7200000, kind: 'WEAK_WIFI', why: '-78 dBm' }] },
  '/api/dns': { rotulo: 'AdGuard', modo: 'host', host: 'dns.exemplo.com', publicos: [{ nome: 'AdGuard', host: 'dns.exemplo.com' }, { nome: 'Cloudflare', host: 'um.exemplo.com' }, { nome: 'Quad9', host: 'nove.exemplo.com' }],
    meus: [{ nome: 'Da casa', host: 'casa.exemplo.com' }] },
  // Sofy (mascote): partes e movimentos no mesmo formato do SofyMotion.toJson (sofy.js carregar/desenhar leem exatamente estes campos).
  // parts = ponto de giro [x, y] de cada parte; clip.tracks = [parte, início ms, duração ms, curva, [[t, rot, tx, ty, sx, sy]...]].
  '/api/sofy': (() => {
    const pose = (p) => [p, 0, 600, 'OUT', [[0, 0, 0, 0, 1, 1], [1, 4, 0, -2, 1, 1]]];
    const clip = (olhos, boca, ant) => ({
      length_ms: 1200, faces: [[0, olhos, boca]], antennas: ant,
      tracks: ['BODY', 'ANTENNA_LEFT', 'ANTENNA_RIGHT', 'ARM_LEFT', 'ARM_RIGHT', 'FOOT_LEFT', 'FOOT_RIGHT'].map(pose),
    });
    return {
      enabled: false, parts: { BODY: [60, 99], ANTENNA_LEFT: [60, 36], ANTENNA_RIGHT: [60, 36], ARM_LEFT: [14, 62],
        ARM_RIGHT: [106, 62], FOOT_LEFT: [17, 99], FOOT_RIGHT: [103, 99] },
      clips: { HAPPY: clip('^ ^', 'v', [36, 8, 84, 8, false]), SLEEPING: clip('- -', '', [40, 14, 80, 14, false]),
        ATTENTIVE: clip('o o', '-', [34, 6, 86, 6, false]), WORRIED: clip('; ;', '~', [44, 16, 76, 16, false]),
        SURPRISED: clip('O O', 'o', [30, 4, 90, 4, true]) },
    };
  })(),
};
