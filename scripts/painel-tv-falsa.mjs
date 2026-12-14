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
};
