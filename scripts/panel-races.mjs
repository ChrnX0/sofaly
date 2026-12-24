// Painel web com a TV respondendo FORA DE ORDEM, devagar ou caindo no meio, e com a pessoa tocando duas vezes ou saindo da
// página antes da resposta (rodada final de depuração, 24/12/2026). Os outros scripts provam que cada tela abre e que cada
// botão reage; aqui a TV de mentira segura uma resposta escolhida até o teste mandar soltar. Cada caso é um defeito que existia.
// Uso: node scripts/panel-races.mjs [--painel pasta-do-painel] [--so texto] [--parte 1/3] [--chrome caminho]   (sai 1 se algo falhou)
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';
import { RESPOSTAS } from './painel-tv-falsa.mjs';

const require = createRequire(import.meta.url);
let pw;
try { pw = require('playwright'); } catch { pw = require('playwright-core'); }
const opcao = (nome) => (process.argv.includes(nome) ? process.argv[process.argv.indexOf(nome) + 1] : undefined);
// --painel: roda contra outra cópia dos arquivos (a da main antiga, para provar que o caso falhava antes do conserto).
const PAINEL = path.resolve(opcao('--painel') || path.join(path.dirname(fileURLToPath(import.meta.url)), '..', 'app/src/main/assets/painel'));
const TIPOS = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png',
  '.woff2': 'font/woff2', '.webmanifest': 'application/manifest+json' };

// ---------- a TV de mentira ----------
const CAI = Symbol('a TV some no meio da resposta');
const erro = (status, corpo) => ({ [CAI]: false, status, corpo });
const PRECISA_PIN = erro(403, { precisaPin: true, erro: 'PIN' });
/** rotas['GET /api/x'] = (corpo, url) => resposta | erro(...) | CAI | promessa disso. Sem rota: a TV de exemplo. */
let rotas = {};
let chamadas = [];
let cssAntigo = false;
const pedidos = (rota) => chamadas.filter((c) => c.rota === rota);
/** Uma resposta segurada: a rota espera [solta](valor). */
function segura() { let solta; const espera = new Promise((ok) => { solta = ok; }); return { espera, solta }; }

const servidor = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
  if (url.pathname.startsWith('/api/')) {
    let texto = '';
    req.on('data', (d) => { texto += d; });
    req.on('end', async () => {
      const rota = `${req.method} ${url.pathname}`;
      let corpo = {};
      try { corpo = texto ? JSON.parse(texto) : {}; } catch { /* envio de arquivo */ }
      chamadas.push({ rota, corpo, url });
      if (url.pathname === '/api/eventos') { res.writeHead(204); res.end(); return; }
      const r = rotas[rota] ? await rotas[rota](corpo, url, res) : (RESPOSTAS[url.pathname] || {});
      // Cabeçalho inválido, e não só fechar a conexão: o fetch falha igual, mas o Chrome às vezes refaz sozinho o GET de uma
      // conexão que só fechou (a página nunca via a falha, e a conta de pedidos do caso andava a mais; 24/12/2026).
      if (r === CAI) { req.socket.end('HTTP/1.1 200 OK\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\n'); return; }
      const falhou = r && typeof r === 'object' && CAI in r;
      res.writeHead(falhou ? r.status : 200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify(falhou ? r.corpo : r));
    });
    return;
  }
  const arq = path.join(PAINEL, path.normalize(url.pathname === '/' ? 'index.html' : url.pathname.slice(1)).replace(/^(\.\.[/\\])+/, ''));
  if (!arq.startsWith(PAINEL) || !fs.existsSync(arq) || fs.statSync(arq).isDirectory()) { res.writeHead(404); res.end(); return; }
  res.writeHead(200, { 'Content-Type': TIPOS[path.extname(arq)] || 'application/octet-stream' });
  // cssAntigo: o Chrome 74 a 104 descarta a regra inteira que usa :has(); aqui o nome trocado faz o Chrome novo descartar também.
  if (cssAntigo && arq.endsWith('.css')) { res.end(fs.readFileSync(arq, 'utf8').replace(/:has\(/g, ':sem-has(')); return; }
  fs.createReadStream(arq).pipe(res);
});
await new Promise((r) => servidor.listen(0, '127.0.0.1', r));
const BASE = `http://127.0.0.1:${servidor.address().port}/`;

// ---------- o navegador ----------
const chrome = opcao('--chrome');
const navegador = await pw.chromium.launch(chrome ? { executablePath: chrome } : (process.env.CI ? { channel: 'chrome' } : {}));
const falhas = [];
let casoAtual = '';
const ok = (cond, msg) => { if (cond) console.log('  ok:', msg); else { falhas.push(`${casoAtual}: ${msg}`); console.log('  FALHOU:', msg); } };
const ir = async (p, aba) => { await p.evaluate((a) => mudarAba(a, false), aba); await p.waitForTimeout(250); };
/** Espera [cond] ficar verdadeira (até [ms]); devolve se ficou. */
async function ate(cond, ms = 3000) {
  for (const fim = Date.now() + ms; Date.now() < fim;) { if (await cond()) return true; await new Promise((r) => setTimeout(r, 40)); }
  return !!await cond();
}
const espera = (ms) => new Promise((r) => setTimeout(r, ms));

const casos = [];
const caso = (nome, fazer, extra = {}) => casos.push({ nome, fazer, ...extra });

// ---------- câmera e microfone ----------
/** Câmera de mentira que demora: cada pedido fica preso até window.liberarMidia(); window.vivas() conta as ligadas. */
const CAMERA_LENTA = () => {
  const presos = [], fluxos = [];
  window.liberarMidia = () => { while (presos.length) presos.shift()(); };
  window.vivas = () => fluxos.filter((f) => f.getTracks().some((t) => t.readyState === 'live')).length;
  window.pedidosDeMidia = () => presos.length;
  window.ligacoes = 0;   // a TV aceita o microfone ou a câmera (um celular por vez)
  window.WebSocket = class { constructor() { window.ligacoes++; this.readyState = 1; this.bufferedAmount = 0; setTimeout(() => this.onopen && this.onopen(), 20); } send() {} close() { this.readyState = 3; } };
  Object.defineProperty(navigator.mediaDevices, 'getUserMedia', { value: () => new Promise((certo) => {
    presos.push(() => { const f = document.createElement('canvas').captureStream(1); fluxos.push(f); certo(f); });
  }) });
};
caso('câmera do QR: sair da página antes de ela abrir', async ({ p }) => {
  await ir(p, 'sistema');
  await p.evaluate(() => { $('btnLerRecuperacao').click(); });
  await ate(() => p.evaluate(() => pedidosDeMidia() === 1));
  await p.evaluate(() => { pararQrRestaurar(); liberarMidia(); });
  await espera(400);
  ok(await p.evaluate(() => vivas()) === 0, 'a câmera que abriu tarde é desligada');
}, { inicio: CAMERA_LENTA });
caso('câmera do QR: dois toques', async ({ p }) => {
  await ir(p, 'sistema');
  await p.evaluate(() => { $('btnLerRecuperacao').click(); $('btnLerRecuperacao').click(); });
  await ate(() => p.evaluate(() => pedidosDeMidia() === 2));
  await p.evaluate(() => liberarMidia());
  await espera(400);
  await p.evaluate(() => pararQrRestaurar());
  ok(await p.evaluate(() => vivas()) === 0, 'fechar desliga todas as câmeras');
}, { inicio: CAMERA_LENTA });
caso('microfone na TV: sair da página antes de ele abrir', async ({ p }) => {
  await ir(p, 'celular');
  await p.evaluate(() => $('btnMicTv').click());
  await ate(() => p.evaluate(() => pedidosDeMidia() === 1));
  await ir(p, 'inicio');
  await p.evaluate(() => liberarMidia());
  await espera(500);
  ok(await p.evaluate(() => ligacoes) === 0, 'não ocupa o microfone da TV');
  ok(await p.evaluate(() => vivas()) === 0, 'o microfone que abriu tarde é desligado');
}, { inicio: CAMERA_LENTA });

// ---------- arquivos ----------
const PASTAS = (corpo, url) => {
  const c = url.searchParams.get('caminho') || '';
  return { caminho: c, livre: 5e9, total: 8e9, cortado: false, itens: c === '' ? [{ nome: 'Filmes', pasta: true, modificado: 1 }, { nome: 'Fotos', pasta: true, modificado: 1 }]
    : [{ nome: 'Dentro', pasta: true, modificado: 1 }, { nome: 'a.bin', pasta: false, tamanho: 10, modificado: 1 }] };
};
caso('arquivos: a TV falha ao abrir uma pasta', async ({ p }) => {
  let falha = false;
  rotas['GET /api/arquivos'] = (c, u) => (falha ? CAI : PASTAS(c, u));
  await ir(p, 'arquivos');
  await p.evaluate(() => abrirPasta('Filmes'));
  falha = true;
  await p.evaluate(() => abrirPasta('Filmes/Dentro'));
  ok(await p.evaluate(() => pastaAtual) === 'Filmes', 'a pasta atual continua a que está na tela (não vira a raiz)');
});

// ---------- vídeo e foto ----------
caso('vídeo ao vivo: sair da página antes de a TV responder', async ({ p }) => {
  let caiu = false;
  rotas['GET /api/extras/video'] = (c, u, res) => { res.on('close', () => { caiu = true; }); return new Promise(() => {}); };
  await ir(p, 'controle');
  await p.evaluate(() => $('btnVideoControle').click());
  await ate(() => pedidos('GET /api/extras/video').length);
  await ir(p, 'inicio');
  ok(await ate(() => caiu, 1500), 'o pedido é cortado (a TV só grava para um por vez)');
  await ir(p, 'controle');
  ok(await p.evaluate(() => $('videoControle').hidden && !$('btnVideoControle').hidden), 'ao voltar, o Controle mostra a foto');
});

// Duas imagens de 320x180 em H.264, a vermelha (SPS, PPS e quadro inteiro) e a verde (só a diferença), como o screenrecord manda.
const VERMELHO_E_VERDE = Buffer.from(
  'AAAAAWdCwA3ZAUGfnwEQAAADABAAAAMDwPFCpIAAAAABaMuDyyAAAAFliIQK8RigACOnHAAEIeOAAI50nJycnJycnJycnJycnJycnJycnXXXXXXXXXXX'
  + 'XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX'
  + 'XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXgAAAAFBmjgX8bigDHAAEOWO'
  + 'AAI4uJ8T4nxPifE+J8T4nxPifE+J8T4nxPifE+J8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/'
  + 'n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8'
  + '/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n8/n'
  + '8/n8/n8/n8/n8/n8/n8/n8A=', 'base64');
const NALS = VERMELHO_E_VERDE.toString('latin1').split(/(?=\0\0\0\x01)/).flatMap((n) => n.split(/(?<!\0)(?=\0\0\x01)/)).map((n) => Buffer.from(n, 'latin1'));
const quadroDeVideo = (nal) => { const t = Buffer.alloc(4); t.writeUInt32BE(nal.length); return Buffer.concat([t, nal]); };
const PAROU = Buffer.alloc(4);   // quadro vazio: a tela da TV parou de mudar (VideoAoVivo.repassar)
/** A cor no meio do vídeo do Controle: 'vermelho', 'verde' ou 'preto' (nada desenhado). */
const corDoVideo = (p) => p.evaluate(() => {
  const c = document.createElement('canvas'); c.width = c.height = 1;
  const x = c.getContext('2d'); x.drawImage($('videoControle'), 0, 0, 1, 1);
  const [r, g] = x.getImageData(0, 0, 1, 1).data;
  return r > 100 ? 'vermelho' : g > 100 ? 'verde' : 'preto';
});
caso('vídeo ao vivo: a tela da TV está parada', async ({ p }) => {
  let tv;
  rotas['GET /api/extras/video'] = (c, u, res) => { tv = res; res.writeHead(200); res.flushHeaders(); return new Promise(() => {}); };
  await ir(p, 'controle');
  await p.evaluate(() => $('btnVideoControle').click());
  await ate(() => tv);
  for (const n of NALS.slice(0, -1)) tv.write(quadroDeVideo(n));
  tv.write(PAROU);
  ok(await ate(async () => await corDoVideo(p) === 'vermelho'), 'o único quadro que a TV mandou aparece');
  tv.write(PAROU);   // a TV repete o aviso a cada segundo
  await espera(300);
  tv.write(quadroDeVideo(NALS.at(-1))); tv.write(PAROU);
  ok(await ate(async () => await corDoVideo(p) === 'verde'), 'a tela mudou uma vez só: aparece como ela ficou, não um passo atrás');
  tv.end();
});
const PONTO = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==', 'base64');   // PNG de 1 ponto
caso('vídeo ao vivo: enquanto ele não começa', async ({ p }) => {
  rotas['GET /api/tela/foto'] = (c, u, res) => { res.writeHead(200, { 'Content-Type': 'image/png' }); res.end(PONTO); return new Promise(() => {}); };
  rotas['GET /api/extras/video'] = () => new Promise(() => {});
  await ir(p, 'controle');
  await ate(() => p.evaluate(() => !$('fotoTela').hidden));
  await p.evaluate(() => $('btnVideoControle').click());
  ok(await p.evaluate(() => $('videoControle').poster && $('videoControle').poster === $('fotoTela').src), 'a última foto fica no lugar, não um quadro preto');
});

// ---------- listas que chegam em outra ordem ----------
caso('apps: o tempo de uso chega antes da lista', async ({ p }) => {
  const lista = segura();
  rotas['GET /api/uso'] = () => ({ minutos: {} });
  rotas['GET /api/apps'] = () => lista.espera;
  await p.evaluate(() => { apps = []; });
  await ir(p, 'apps');
  await espera(300);
  ok(!/Nenhum app/.test(await p.evaluate(() => $('abaApps').innerText)), 'não diz "Nenhum app" enquanto a lista não chegou');
  lista.solta(RESPOSTAS['/api/apps']);
});
const REDE = (horas) => ({ agora: 1.8e12, desde: 1.8e12 - horas * 3600e3, amostras: [], quedas: [],
  resumo: { coberturaMs: horas * 3600e3, foraMs: 0, quedasInternet: 0, quedasDns: 0, maiorQuedaMs: 0, latMedia: 10, latP95: 20, dbmMedio: -50 }, eventos: [], donos: [], intervaloMin: 5 });
caso('rede: "7 dias" tocado antes de "24 h" responder', async ({ p }) => {
  const dia = segura();
  rotas['GET /api/rede/historico'] = (c, u) => (u.searchParams.get('horas') === '24' ? dia.espera : REDE(168));
  await ir(p, 'avancado');
  await p.evaluate(() => { horasRede = 168; return carregarRede(); });
  const antes = await p.evaluate(() => $('abaAvancado').innerText);
  dia.solta(REDE(24));
  await espera(300);
  ok(await p.evaluate(() => $('abaAvancado').innerText) === antes, 'a resposta velha não troca o que a última escolha mostrou');
});
caso('listas de apps: trocar de modo com a lista anterior no ar', async ({ p }) => {
  const tela = segura();
  rotas['GET /api/app-choices'] = (c, u) => (u.searchParams.get('mode') === 'hidden' ? tela.espera
    : { mode: u.searchParams.get('mode'), delegateAvailable: true, apps: [{ pkg: 'com.certo', name: 'Do modo novo', marked: false }] });
  await ir(p, 'apps');
  await p.evaluate(() => [...$('appcModos').querySelectorAll('button')].find((b) => b.textContent === 'Jogar').click());
  await espera(250);
  tela.solta({ mode: 'hidden', delegateAvailable: true, apps: [{ pkg: 'com.errado', name: 'Do modo velho', marked: false }] });
  await espera(250);
  const t = await p.evaluate(() => $('listaAppc').innerText);
  ok(/Do modo novo/.test(t) && !/Do modo velho/.test(t), 'fica a lista do modo escolhido por último');
});

// ---------- despertador, rotinas e botões do controle ----------
const ALARMES = { alarmes: [{ id: 1, horario: '07:00', dias: 0, nome: 'Um', ativo: true, som: 0 }, { id: 2, horario: '08:00', dias: 0, nome: 'Dois', ativo: true, som: 0 }], cenas: [], rampas: [90, 120] };
caso('despertador: a chave de um alarme com o editor de outro aberto', async ({ p }) => {
  rotas['GET /api/alarms'] = () => ALARMES;
  rotas['POST /api/alarms'] = () => ALARMES;
  await ir(p, 'casa');
  await p.evaluate(() => { document.querySelectorAll('#listaAlarmes .botao-secundario')[0].click(); $('almNome').value = 'Nome novo'; });
  await p.evaluate(() => document.querySelectorAll('#listaAlarmes input[type=checkbox]')[1].click());
  await ate(() => pedidos('POST /api/alarms').length); await espera(200);
  ok(await p.evaluate(() => !$('editorAlarme').hidden && $('almNome').value === 'Nome novo'), 'o editor continua aberto com o que foi digitado');
});
caso('despertador e rotinas: a chave da lista só manda o ligado', async ({ p }) => {
  rotas['GET /api/alarms'] = () => ALARMES;
  rotas['POST /api/alarms'] = () => ALARMES;
  const ROT = { rotinas: [{ id: 3, hora: '07:00', dias: 127, acao: 'ligar', pacote: '', cena: '', ocioso: 0, ativa: true }], cenas: [], ociosoOpcoes: [0] };
  rotas['GET /api/routines'] = () => ROT;
  rotas['POST /api/routines'] = () => ROT;
  await ir(p, 'casa');
  await p.evaluate(() => { document.querySelector('#listaAlarmes input[type=checkbox]').click(); document.querySelector('#listaRotinas input[type=checkbox]').click(); });
  await ate(() => pedidos('POST /api/alarms').length && pedidos('POST /api/routines').length);
  const a = pedidos('POST /api/alarms')[0].corpo; const r = pedidos('POST /api/routines')[0].corpo;
  ok(a.ativo === false && !('horario' in a), 'o alarme vai sem a hora que o painel tinha guardado');
  ok(r.ativa === false && !('hora' in r), 'a rotina vai sem a hora que o painel tinha guardado');
});
caso('despertador: dois toques em Salvar', async ({ p }) => {
  const s = segura();
  rotas['GET /api/alarms'] = () => ALARMES;
  rotas['POST /api/alarms'] = () => s.espera;
  await ir(p, 'casa');
  await p.evaluate(() => { $('btnNovoAlarme').click(); const b = $('editorAlarme').querySelector('button[type=submit]'); b.click(); b.click(); });
  await espera(300);
  ok(pedidos('POST /api/alarms').length === 1, `cria um alarme só (foram ${pedidos('POST /api/alarms').length})`);
  s.solta(ALARMES);
});
caso('rotinas: a lista de apps falhou uma vez', async ({ p }) => {
  let falha = true;
  rotas['GET /api/routines'] = () => ({ rotinas: [], cenas: [], ociosoOpcoes: [0] });
  rotas['GET /api/apps'] = () => (falha ? CAI : RESPOSTAS['/api/apps']);
  await ir(p, 'casa');
  await p.evaluate(() => $('btnNovaRotina').click()); await espera(300);
  falha = false;
  await p.evaluate(() => { $('btnCancelarRotina').click(); $('btnNovaRotina').click(); }); await espera(300);
  ok(await p.evaluate(() => $('rotApp').options.length) > 1, 'na próxima abertura a lista de apps aparece');
});
caso('botões do controle: salvar enquanto o editor troca de botão', async ({ p }) => {
  const TECLAS = { cenas: [], rotulosApps: {}, teclas: [{ codigo: 1, nome: 'Vermelho', gestos: { toque: 'app:com.a' } }, { codigo: 2, nome: 'Verde', gestos: { toque: 'app:com.b' } }] };
  const a = segura();
  let vez = 0;
  rotas['GET /api/remote-keys'] = () => TECLAS;
  rotas['POST /api/remote-keys'] = () => TECLAS;
  rotas['GET /api/apps'] = () => (vez++ ? a.espera : CAI);   // a 1ª falha (nada guardado); a 2ª demora
  await ir(p, 'casa');
  await p.evaluate(() => { $('tecBotaoSelect').value = '1'; $('btnConfigurarTecla').click(); }); await espera(300);
  await p.evaluate(() => { $('tecBotaoSelect').value = '2'; $('btnConfigurarTecla').click(); }); await espera(150);
  await p.evaluate(() => $('editorBotaoControle').querySelector('button[type=submit]').click());
  await ate(() => pedidos('POST /api/remote-keys').length, 1500);
  const c = (pedidos('POST /api/remote-keys')[0] || { corpo: { gestos: {} } }).corpo;
  ok(c.tecla !== 2 || c.gestos.toque === 'app:com.b', `o botão 2 não recebe os gestos do botão 1 (tecla ${c.tecla}, ${c.gestos.toque})`);
  a.solta(RESPOSTAS['/api/apps']);
});

// ---------- esperas que não podem morrer numa resposta perdida ----------
const SERVICOS = (extra = {}) => ({ listas: [], atribuicaoTmdb: '', servicos: [
  { id: 'trakt', nome: 'Trakt', login: 'codigo', situacao: 'entrando', sessao: { estado: 'esperando', codigo: 'ABCD', url: 'https://exemplo.com', urlDireta: 'https://exemplo.com', restaMs: 1000, ...extra } },
  { id: 'mdblist', nome: 'MDBList', login: 'chave', situacao: 'desligado' }] });
caso('serviços: digitar a chave de um enquanto outro espera o código', async ({ p }) => {
  let resta = 90000;
  rotas['GET /api/servicos'] = () => SERVICOS({ restaMs: resta -= 3000 });
  await ir(p, 'tvfilmes');
  await p.evaluate(() => { document.querySelector('#cfgServicos input[type=password]').value = 'minhachave1234567'; });
  const n = pedidos('GET /api/servicos').length;
  await ate(() => pedidos('GET /api/servicos').length > n, 5000); await espera(200);
  ok(await p.evaluate(() => document.querySelector('#cfgServicos input[type=password]').value) === 'minhachave1234567', 'a pergunta de 3 em 3 s não apaga a chave digitada');
});
caso('serviços: uma resposta perdida durante a espera do código', async ({ p }) => {
  let vez = 0;
  rotas['GET /api/servicos'] = () => (++vez === 2 ? CAI : SERVICOS());
  await ir(p, 'tvfilmes');
  ok(await ate(() => vez >= 3, 8000), 'a página volta a perguntar');
});
caso('Claude pela internet: uma resposta perdida durante a configuração', async ({ p }) => {
  let vez = 0;
  const MCP = { ligado: true, rede: false, endereco: '', atalhos: '', passo: { id: 'entrar', titulo: 'Entre', texto: 'x', qr: false } };
  rotas['GET /api/mcp'] = () => (vez++ >= 2 && vez < 5 ? CAI : MCP);
  await ir(p, 'remoto');
  ok(await ate(() => vez >= 6, 14000), 'a página volta a perguntar');
});
caso('pendrive: uma resposta perdida durante a cópia', async ({ p }) => {
  let vez = 0;
  rotas['GET /api/storage'] = () => (++vez === 2 ? CAI : { ...RESPOSTAS['/api/storage'], tarefa: 'formatar' });
  await ir(p, 'sistema');
  ok(await ate(() => vez >= 3, 13000), 'a página volta a perguntar');
});
caso('Transmitir: a TV some no meio do envio', async ({ p }) => {
  rotas['GET /api/cast/estado'] = () => CAI;
  await p.evaluate(() => {   // 20 perguntas de 2 em 2 s viram 20 de 5 ms
    const real = window.setTimeout;
    window.setTimeout = (f, ms, ...r) => real(f, ms === 2000 ? 5 : ms, ...r);
    mostrar($('statusConfig'), 'Enviando…'); window.fimDoEnvio = false;
    acompanharEnvio($('statusConfig')).then(() => { window.fimDoEnvio = true; });
  });
  await ate(() => p.evaluate(() => fimDoEnvio), 8000);
  ok(await p.evaluate(() => $('statusConfig').textContent) !== 'Enviando…', 'o cartão diz que a TV não respondeu');
});

// ---------- atalhos e Desfazer ----------
caso('Transmitir uma foto: dois toques enquanto a TV procura', async ({ p }) => {
  const s = segura();
  rotas['GET /api/cast/aparelhos'] = () => s.espera;
  await p.evaluate(() => { const b = botaoTransmitir('foto', 'a.jpg', $('statusFotos')); $('gradeFotos').append(b); b.click(); b.click(); });
  await ate(() => pedidos('GET /api/cast/aparelhos').length === 2);
  s.solta({ aparelhos: [{ id: '1', nome: 'Quarto' }] }); await espera(250);
  ok(await p.evaluate(() => document.querySelectorAll('.cast-escolha').length) === 1, 'uma lista de TVs só');
});
caso('estrelas: duas seguidas antes de a TV responder', async ({ p }) => {
  let gravado = [];
  rotas['GET /api/config'] = () => ({ atalhos: gravado });
  rotas['POST /api/config'] = async (c) => { await espera(200); if (c.campo === 'atalhos') gravado = c.valor; return { atalhos: gravado }; };
  await p.evaluate(() => { alternarAtalho('bloco:cartaoFamilia'); alternarAtalho('bloco:cartaoMural'); });
  await ate(() => pedidos('POST /api/config').length === 2, 2000); await espera(400);
  ok(gravado.length === 2, `as duas ficam (${gravado.join(', ')})`);
});
caso('atalho da Início: PIN cancelado', async ({ p }) => {
  const campo = await p.evaluate(() => document.querySelector('[data-atalho^="config:"] input[type=checkbox]').closest('[data-atalho]').dataset.atalho.slice(7));
  rotas['GET /api/config'] = () => ({ atalhos: ['config:' + campo], [campo]: false });
  rotas['POST /api/config'] = () => PRECISA_PIN;
  await p.evaluate(() => desenharAtalhos());
  await p.evaluate(() => document.querySelector('#listaAtalhos input[type=checkbox]').click());
  await p.waitForSelector('#modal:not([hidden])');
  await p.click('#btnCancelarModal'); await espera(200);
  ok(!await p.evaluate(() => document.querySelector('#listaAtalhos input[type=checkbox]').checked), `o interruptor (${campo}) volta para desligado`);
});
caso('Desfazer que falha não engana a próxima mudança', async ({ p }) => {
  await p.evaluate(() => { avisoDesfazer('Um', true, async () => { throw new Error('a TV recusou'); }); });
  await p.evaluate(() => document.querySelector('#toasts .toast-desfazer button').click());
  await espera(700);   // o primeiro aviso já saiu da tela
  await p.evaluate(() => avisoDesfazer('Outro', true, async () => {}));
  await espera(100);
  ok(await p.evaluate(() => !!document.querySelector('#toasts .toast-desfazer button')), 'a mudança seguinte ganha o próprio Desfazer');
});

// ---------- a ação feita não pode parecer cancelada ----------
/** Responde "falta o PIN" até a página confirmar o PIN; depois, [resposta]. */
const comPinDepois = (rota, resposta) => {
  let confirmado = false;
  rotas['POST /api/confirmar'] = () => { confirmado = true; return { ok: true }; };
  rotas[rota] = () => (confirmado ? resposta : PRECISA_PIN);
};
const darPin = async (p) => {
  await p.waitForSelector('#modal:not([hidden])');
  await p.click('#btnOkModal');
  await p.waitForSelector('#pinModal:not([hidden])');
  await p.fill('#pinModal', '123456'); await p.click('#btnOkModal');
  await p.waitForSelector('#modal', { state: 'hidden' });
};
caso('despertador: salvar que pede o PIN', async ({ p }) => {
  const nova = { ...ALARMES, alarmes: [{ id: 9, horario: '06:15', dias: 0, nome: 'Criado', ativo: true, som: 0 }] };
  rotas['GET /api/alarms'] = () => ALARMES;
  comPinDepois('POST /api/alarms', nova);
  await ir(p, 'casa');
  await p.evaluate(() => { $('btnNovoAlarme').click(); $('editorAlarme').querySelector('button[type=submit]').click(); });
  await darPin(p); await espera(200);
  ok(await p.evaluate(() => $('editorAlarme').hidden && /Criado/.test($('listaAlarmes').innerText)), 'depois do PIN o editor fecha e a lista mostra o alarme');
});
caso('listas de apps: delegar', async ({ p }) => {
  const lista = (marcado) => ({ mode: 'delegate', delegateAvailable: true, apps: [{ pkg: 'com.a', name: 'App A', marked: marcado }] });
  rotas['GET /api/app-choices'] = (c, u) => ({ ...lista(false), mode: u.searchParams.get('mode') });
  comPinDepois('POST /api/app-choices/toggle', lista(true));
  await ir(p, 'apps');
  await p.evaluate(() => [...$('appcModos').querySelectorAll('button')].find((b) => /Delegar/.test(b.textContent)).click());
  await ate(() => p.evaluate(() => !!$('listaAppc').querySelector('button')));
  await p.evaluate(() => $('listaAppc').querySelector('button').click());
  await darPin(p); await espera(200);
  ok(await p.evaluate(() => $('statusAppc').textContent) === 'Lista atualizada.', 'a página diz que a lista mudou');
  ok(pedidos('POST /api/app-choices/toggle').every((c) => c.corpo.marked === true), 'o pedido diz como deve ficar (a TV pode já ter mudado)');
});
caso('controle parental: o pedido diz como o canal deve ficar', async ({ p }) => {
  rotas['GET /api/parental/categories'] = () => ({ categorias: [{ nome: 'Filmes', canais: 1, bloqueada: false }], infantis: [{ nome: 'Desenhos', tv: 1, filmes: 0, series: 0, marcada: true }] });
  rotas['GET /api/parental/channels'] = () => ({ total: 1, canais: [{ id: 'a:1', nome: 'Canal 1', bloqueado: false }] });
  rotas['POST /api/parental/toggle'] = (c) => ({ marcado: c.marked, limite: false });
  await p.evaluate(() => carregarBloqueio());
  await p.evaluate(() => $('listaBloqueio').querySelector('.link').click());
  await ate(() => p.evaluate(() => !!$('listaBloqueio').querySelector('.canais-da-categoria button')));
  await p.evaluate(() => { $('listaBloqueio').querySelector('.canais-da-categoria button').click(); });
  await ate(() => pedidos('POST /api/parental/toggle').length === 1);
  await p.evaluate(() => { $('listaInfantis').querySelector('button').click(); $('listaBloqueio').querySelector('button').click(); });
  await ate(() => pedidos('POST /api/parental/toggle').length === 3);
  const quer = Object.fromEntries(pedidos('POST /api/parental/toggle').map((c) => [c.corpo.tipo, c.corpo.marked]));
  ok(quer.canal === true && quer.grupo === true && quer.infantil === false, 'bloquear pede "bloqueado": com a lista atrasada não libera');
});
caso('AdGuard: serviço marcado e ainda não salvo, e a pausa acaba', async ({ p }) => {
  const conta = () => ({ chave: 'x…y', ligada: true, dnsAtivo: true, pausaAte: 0, familia: { ligada: true, youtubeSeguro: false, buscaSegura: false, adulto: true, servicos: ['roblox'] } });
  rotas['GET /api/adguard'] = conta;
  rotas['GET /api/adguard/stats'] = () => ({ consultas: 0, bloqueadas: 0, porcento: 0, dominios: [] });
  rotas['GET /api/adguard/services'] = () => ({ servicos: [{ id: 'roblox', nome: 'Roblox' }, { id: 'tiktok', nome: 'TikTok' }] });
  rotas['POST /api/adguard/family'] = (c) => ({ ...conta(), familia: c });
  await p.evaluate(() => carregarAdGuard());
  await p.evaluate(() => $('btnServicosAdGuard').click());
  await ate(() => p.evaluate(() => $('servicosAdGuard').querySelectorAll('input').length === 2));
  await p.evaluate(() => { $('servicosAdGuard').querySelectorAll('input')[1].click(); $('chkAdgYoutube').click(); });
  await p.evaluate(() => carregarAdGuard());
  ok(await p.evaluate(() => $('chkAdgYoutube').checked && $('servicosAdGuard').querySelectorAll('input')[1].checked), 'o que foi marcado continua na tela');
  await p.evaluate(() => { $('btnSalvarFamiliaAdGuard').click(); });
  await p.click('#btnOkModal');
  await ate(() => pedidos('POST /api/adguard/family').length === 1);
  const c = (pedidos('POST /api/adguard/family')[0] || { corpo: { servicos: [] } }).corpo;
  ok(c.servicos.includes('tiktok') && c.servicos.includes('roblox') && c.youtubeSeguro, 'Salvar manda o que a tela mostra');
  await espera(200);
  rotas['GET /api/adguard'] = () => ({ ...conta(), familia: { ...conta().familia, servicos: [] } });
  await p.evaluate(() => carregarAdGuard());
  ok(await p.evaluate(() => !$('servicosAdGuard').querySelector('input:checked')), 'sem nada pendente, as caixas seguem a TV');
});
caso('família conectada: trocar o link', async ({ p }) => {
  comPinDepois('POST /api/family-link/rotate', RESPOSTAS['/api/family-link'] || {});
  await ir(p, 'casa');
  await p.evaluate(() => $('btnFamcTrocar').click());
  await darPin(p); await espera(200);
  ok(await p.evaluate(() => $('statusFamiliaConectada').textContent) === 'Link trocado.', 'a página diz que o link foi trocado');
});
caso('busca: pedir letra maior com a letra já no máximo', async ({ p }) => {
  const itens = (semEfeito) => p.evaluate((s) => {
    estadoConfig = { ...(estadoConfig || {}), pedidoFrases: 'TEXT_BIGGER=letra maior', pedidosSemEfeito: s };
    return !!itemDoPedido('deixa a letra maior');
  }, semEfeito);
  ok(await itens([]), 'com espaço para crescer, "Fazer agora" aparece');
  ok(!await itens(['text_bigger']), 'no limite, a página não promete o que a TV não faz');
});

// ---------- o que a pessoa digitou não some ----------
const ROTEADOR = { endereco: '', chave: '', certificado: '', ligado: false, avisoNovos: false, conhecidos: 0, pronto: false };
caso('roteador: endereço e chave digitados, e a chave de ligar tocada antes de Salvar', async ({ p }) => {
  rotas['GET /api/roteador'] = () => ROTEADOR;
  rotas['POST /api/roteador/config'] = (c) => (c.endereco ? erro(400, { erro: 'endereço inválido' }) : { ...ROTEADOR, ligado: true });
  await p.evaluate(() => carregarRoteador());
  await p.evaluate(() => { $('campoEnderecoRoteador').value = '10.0.0.1'; $('campoChaveRoteador').value = 'chave-comprida'; $('chkRoteadorLigado').click(); });
  await ate(() => p.evaluate(() => $('statusRoteador').textContent === 'Salvo.'));
  const campos = () => p.evaluate(() => $('campoEnderecoRoteador').value + '|' + $('campoChaveRoteador').value);
  ok(await campos() === '10.0.0.1|chave-comprida', 'ligar a leitura não apaga o que foi digitado');
  await p.evaluate(() => { $('campoEnderecoRoteador').value = '10.0.0.1'; $('campoChaveRoteador').value = 'chave-comprida'; $('formRoteador').requestSubmit(); });
  await ate(() => pedidos('GET /api/roteador').length === 2); await espera(200);
  ok(await campos() === '10.0.0.1|chave-comprida', 'a TV recusou: os campos ficam para corrigir');
});
caso('Claude pela internet: atalhos digitados enquanto a página pergunta o passo', async ({ p }) => {
  rotas['GET /api/mcp'] = () => ({ ligado: true, rede: false, atalhos: 'velho', logins: 0, passo: { id: 'login', titulo: 'T', texto: 'x' } });
  await p.evaluate(() => carregarMcp());
  await p.evaluate(() => { $('campoAtalhos').value = 'novo atalho'; $('campoAtalhos').blur(); return carregarMcp(); });
  ok(await p.evaluate(() => $('campoAtalhos').value) === 'novo atalho', 'o texto digitado fica');
});
caso('DNS: endereço digitado e o quadro cancelado', async ({ p }) => {
  await p.evaluate(() => { $('campoEnderecoDns').value = 'dns.exemplo.com'; $('formDns').requestSubmit(); });
  await p.waitForSelector('#modal:not([hidden])'); await p.click('#btnCancelarModal'); await espera(150);
  ok(await p.evaluate(() => $('campoEnderecoDns').value) === 'dns.exemplo.com', 'o endereço continua no campo');
});
caso('Controle: digitar enquanto o texto anterior vai', async ({ p }) => {
  const s = segura();
  rotas['POST /api/tela/texto'] = () => s.espera;
  await ir(p, 'controle');
  await p.evaluate(() => { $('aoVivo').checked = false; $('campoTexto').value = 'um'; $('formTexto').requestSubmit(); });
  await ate(() => pedidos('POST /api/tela/texto').length);
  await p.evaluate(() => { $('campoTexto').value = 'um dois'; });
  s.solta({ ok: true }); await espera(250);
  ok(await p.evaluate(() => $('campoTexto').value) === 'um dois', 'o texto novo fica');
});
caso('desligar sozinha: a TV não gravou', async ({ p }) => {
  rotas['GET /api/tv/autodesligar'] = () => ({ minutos: 0, opcoes: [0, 60, 120] });
  rotas['POST /api/tv/autodesligar'] = () => CAI;
  await p.evaluate(() => carregarAutoDesligar());
  await p.evaluate(() => { $('autoDesligar').value = '120'; $('autoDesligar').dispatchEvent(new Event('change')); }); await espera(300);
  ok(await p.evaluate(() => $('autoDesligar').value) === '0', 'a escolha volta ao que vale na TV');
});
caso('canais bloqueados: a conta foi cadastrada depois de abrir a lista vazia', async ({ p }) => {
  let vazio = true;
  rotas['GET /api/parental/categories'] = () => (vazio ? { vazio: true, categorias: [], infantis: [] } : { categorias: [{ nome: 'Filmes', canais: 3 }], infantis: [] });
  const abrir = async () => { await p.evaluate(() => { $('detBloqueio').open = false; }); await espera(80); await p.evaluate(() => { $('detBloqueio').open = true; }); await espera(250); };
  await abrir(); vazio = false; await abrir();
  ok(/Filmes/.test(await p.evaluate(() => $('listaBloqueio').textContent)), 'ao abrir de novo, as categorias aparecem');
});
caso('compartilhar do celular: entrar pela digital', async ({ p }) => {
  await p.evaluate(() => { history.replaceState(null, '', '/?texto=oi'); return abrirPainel(); }); await espera(200);
  ok(await p.evaluate(() => !$('modal').hidden && /oi/.test($('textoModal').textContent)), 'pergunta se manda para a TV');
});

// ---------- entrar, primeira configuração e endereço seguro ----------
caso('entrar: a TV cai logo depois do PIN', async ({ p }) => {
  rotas['GET /api/estado'] = () => CAI;
  await p.evaluate(() => mostrarEntrar());
  await p.fill('#campoPin', '000000'); await p.click('#btnEntrar');
  await ate(() => p.evaluate(() => !$('btnEntrar').disabled)); await espera(200);
  ok(await p.isVisible('#erroEntrar'), 'a tela de entrar mostra o motivo');
});
const CODIGO = 'a'.repeat(48);
caso('primeira configuração: a TV falha logo depois de criar o PIN', async ({ p }) => {
  let vez = 0, criado = false;
  rotas['POST /api/primeira'] = () => { if (criado) return erro(409, { erro: 'esta TV já tem PIN' }); criado = true; return { ok: true }; };
  rotas['GET /api/primeira/tv'] = () => (++vez === 1 ? CAI : { idiomaTv: 'Português', audio: 'pt', contasTv: 0 });
  await p.evaluate((c) => iniciarPrimeira(c), CODIGO);
  await p.fill('#primeiraPin', '123456'); await p.fill('#primeiraPin2', '123456');
  await p.click('#btnPrimeiraOk'); await espera(300);
  await p.evaluate(() => { for (const i of ['primeiraPin', 'primeiraPin2']) if (!$(i).value) $(i).value = '123456'; });
  await p.click('#btnPrimeiraOk'); await espera(400);
  ok(await p.evaluate(() => !$('telaPrimeira').hidden && $('tituloPrimeira').textContent === 'Idioma'), 'tentar de novo segue para o passo 2');
});
caso('primeira configuração: Voltar por cima do passo que esta TV não tem', async ({ p }) => {
  rotas['GET /api/tv/contas'] = () => ({ existe: false });
  await p.evaluate((c) => { iniciarPrimeira(c); primeira.passo = 4; mostrarPassoPrimeira(); }, CODIGO);
  await p.click('#btnPrimeiraVoltar'); await espera(400);
  ok(await p.evaluate(() => $('tituloPrimeira').textContent) === 'Modo completo', 'volta para o passo anterior de verdade');
});
caso('digital: a tela de entrar aberta não enche a TV de pedidos', async () => {
  await espera(1200);
  const n = pedidos('POST /api/chave/desafio').length;
  ok(n === 1, `um desafio só (foram ${n})`);
}, { rotas: () => { rotas['GET /api/chave/estado'] = () => ({ disponivel: true, temChaves: true }); rotas['POST /api/chave/desafio'] = () => ({ desafio: 'AAAA', rpId: 'x' }); } });

const COM_CADEADO = () => {   // "localhost" faz o papel do endereço https em que este aparelho confia
  // Na página já com cadeado não há o que testar (lá ela é https): a TV de mentira responde "desligado".
  rotas['GET /api/certificado'] = (c, u, res) => ({ pronto: true, ligado: res.req.headers.host.startsWith('127.'), endereco: BASE.replace('127.0.0.1', 'localhost') });
  rotas['POST /api/entrar-qr'] = (c, u, res) => { gastoEm.push(res.req.headers.host.split(':')[0]); return { ok: true }; };
};
const gastoEm = [];   // em que endereço o código do QR foi gasto (a sessão só vale nele)
caso('endereço seguro: o QR da TV entra já no endereço com cadeado', async ({ p }) => {
  ok(await ate(() => new URL(p.url()).hostname === 'localhost'), 'vai para o endereço com cadeado');
  await ate(() => gastoEm.length); await espera(300);
  ok(gastoEm.join() === 'localhost', `o código é gasto uma vez, onde a pessoa fica (foi em: ${gastoEm.join() || 'nenhum'})`);
}, { hash: '#qr=' + CODIGO, rotas: () => { gastoEm.length = 0; COM_CADEADO(); } });
caso('endereço seguro: QR num aparelho que não confia no certificado', async ({ p }) => {
  ok(await ate(() => gastoEm.length), 'entra sem esperar o prazo');
  ok(gastoEm.join() === '127.0.0.1' && new URL(p.url()).hostname === '127.0.0.1', 'entra aqui mesmo');
}, { hash: '#qr=' + CODIGO, rotas: () => { gastoEm.length = 0; COM_CADEADO(); rotas['GET /api/certificado'] = () => ({ pronto: true, ligado: true, endereco: 'https://127.0.0.1:9' }); } });
caso('endereço seguro: QR e a TV demora para dizer se tem cadeado', async ({ p }) => {
  ok(await ate(() => gastoEm.length, 5000), 'entra depois de no máximo 3 s');
  await espera(2500);
  ok(gastoEm.join() === '127.0.0.1' && new URL(p.url()).hostname === '127.0.0.1', 'e a resposta atrasada não troca o endereço de quem já entrou');
}, { hash: '#qr=' + CODIGO, rotas: () => { gastoEm.length = 0; COM_CADEADO(); const certo = rotas['GET /api/certificado']; rotas['GET /api/certificado'] = async (...a) => { await espera(4500); return certo(...a); }; } });
caso('endereço seguro: a primeira configuração abre com cadeado e com o código', async ({ p }) => {
  ok(await ate(() => new URL(p.url()).hostname === 'localhost'), 'vai para o endereço com cadeado');
  ok(await ate(() => p.evaluate((c) => !$('telaPrimeira').hidden && primeira.codigo === c, CODIGO).catch(() => false)), 'o código chega junto');
}, { hash: '#primeira=' + CODIGO, tela: 'telaPrimeira', rotas: COM_CADEADO });
caso('endereço seguro: abrir sem código continua trocando', async ({ p }) => {
  ok(await ate(() => new URL(p.url()).hostname === 'localhost'), 'vai para o endereço com cadeado');
}, { rotas: COM_CADEADO });

// ---------- textos e botões que ficavam errados ----------
caso('Ctrl+K com a caixa vazia', async ({ p }) => {
  await p.evaluate(() => abrirBusca()); await espera(200);
  ok(await p.evaluate(() => [...document.querySelectorAll('#resultadosBusca .tipo')].some((t) => t.textContent === 'Página')), 'mostra as páginas do painel');
});
caso('Copiar tocado duas vezes', async ({ p }) => {
  rotas['GET /api/mcp'] = () => ({ ligado: true, endereco: 'https://exemplo.ts.net/mcp', passo: { id: 'pronto', titulo: '', texto: '' } });
  await ir(p, 'remoto');
  const antes = await p.evaluate(() => $('iaCopiar').textContent);
  await p.evaluate(() => $('iaCopiar').click()); await espera(200);
  await p.evaluate(() => $('iaCopiar').click()); await espera(2000);
  ok(await p.evaluate(() => $('iaCopiar').textContent) === antes, 'o botão volta a dizer Copiar');
}, { contexto: { permissions: ['clipboard-read', 'clipboard-write'] } });
caso('apps de IA liberados: incluir sem ter lido a lista', async ({ p }) => {
  let falha = true;
  rotas['GET /api/extras/mcp/hosts'] = () => (falha ? CAI : { hosts: ['ja.estava.com'] });
  rotas['POST /api/extras/mcp/hosts'] = (c) => ({ hosts: c.hosts });
  await ir(p, 'remoto'); await espera(200);
  falha = false;
  await p.evaluate(() => { $('iaHostNovo').value = 'novo.com'; $('iaHostAdicionar').click(); });
  await p.waitForSelector('#modal:not([hidden])', { timeout: 3000 });
  await p.click('#btnOkModal'); await ate(() => pedidos('POST /api/extras/mcp/hosts').length);
  ok(((pedidos('POST /api/extras/mcp/hosts')[0] || { corpo: {} }).corpo.hosts || []).includes('ja.estava.com'), 'os domínios que já estavam na TV continuam');
});
caso('IA da Sofy: o cartão volta depois de uma falha', async ({ p }) => {
  let falha = true;
  rotas['GET /api/sofy/ai'] = () => (falha ? CAI : { provider: '', budget_usd: 20 });
  await p.evaluate(() => { delete $('sofyIaProvedor').dataset.ligada; return sofyIa(); });
  falha = false;
  await p.evaluate(() => sofyIa());
  ok(await p.evaluate(() => !$('cartaoSofyIa').hidden), 'na visita seguinte o cartão aparece');
});
caso('Enter num link do Controle', async ({ p }) => {
  await ir(p, 'controle');
  await p.evaluate(() => { const d = document.createElement('details'); d.innerHTML = '<summary id="resumoTeste">Mais</summary>x'; $('abaControle').prepend(d); $('resumoTeste').focus(); });
  await p.keyboard.press('Enter'); await espera(300);
  ok(pedidos('POST /api/tela/tecla').length === 0 && await p.evaluate(() => $('resumoTeste').parentElement.open), 'abre a parte na página e não manda OK para a TV');
});

// ---------- pedidos que levam minutos de propósito ----------
caso('instalar da loja: a TV leva 2 minutos para baixar', async ({ p }) => {
  const baixa = segura();
  rotas['POST /api/extras/loja/instalar'] = () => baixa.espera;
  await p.clock.install();   // relógio de mentira: os 2 minutos passam na hora
  await p.evaluate(() => { window.fim = ''; chamar('POST', '/api/extras/loja/instalar', { id: 'x' }).then((r) => { fim = r.resultado; }, (e) => { fim = 'erro: ' + e.message; }); });
  await ate(() => pedidos('POST /api/extras/loja/instalar').length);
  await p.clock.fastForward(120000);
  baixa.solta({ resultado: 'instalado: App 1.0' });
  await ate(() => p.evaluate(() => fim));
  ok(await p.evaluate(() => fim) === 'instalado: App 1.0', 'espera o resultado da TV (não desiste em 1 minuto)');
});
caso('desinstalar: o OK na TV demora e a TV ainda trabalha depois dele', async ({ p }) => {
  const tv = segura();
  rotas['POST /api/apps/com.exemplo/desinstalar'] = () => tv.espera;
  await p.clock.install();
  await p.evaluate(() => { window.fim = ''; chamar('POST', '/api/apps/com.exemplo/desinstalar', {}).then(() => { fim = 'feito'; }, (e) => { fim = 'erro: ' + e.message; }); });
  await ate(() => pedidos('POST /api/apps/com.exemplo/desinstalar').length);
  await p.clock.fastForward(100000);   // até 60 s pela resposta na TV e até 60 s do Android
  tv.solta({ ok: true });
  await ate(() => p.evaluate(() => fim));
  ok(await p.evaluate(() => fim) === 'feito', 'o painel espera a TV terminar');
});
caso('backup da noite: "Fazer agora" que passa de 1 minuto', async ({ p }) => {
  const roda = segura();
  rotas['POST /api/backup/noturno/agora'] = () => roda.espera;
  await ir(p, 'sistema');
  await p.clock.install();
  await p.evaluate(() => $('btnNoturnoAgora').click());
  await ate(() => pedidos('POST /api/backup/noturno/agora').length);
  await p.clock.fastForward(61000);   // a TV espera 60 s antes de dizer que ainda está rodando
  roda.solta({ ...(RESPOSTAS['/api/backup/noturno'] || {}), copias: [], nas: [], nuvens: [], resultado: null });
  await ate(async () => /Ainda rodando/.test(await p.evaluate(() => $('statusNoturno').textContent)));
  ok(/Ainda rodando/.test(await p.evaluate(() => $('statusNoturno').textContent)), 'diz que ainda está rodando, não que falhou');
});
caso('restaurar do Google Drive: o Drive demora a entregar a cópia', async ({ p }) => {
  const drive = segura();
  rotas['POST /api/backup/drive/restaurar'] = () => drive.espera;
  await p.clock.install();
  await p.evaluate(() => { window.fim = ''; chamar('POST', '/api/backup/drive/restaurar', { id: 'x', senha: 'y' }).then((r) => { fim = 'chaves ' + r.chaves; }, (e) => { fim = 'erro: ' + e.message; }); });
  await ate(() => pedidos('POST /api/backup/drive/restaurar').length);
  await p.clock.fastForward(75000);   // 15 s para conectar e até 60 s pela resposta (DriveBackup.pedir)
  drive.solta({ chaves: 40 });
  await ate(() => p.evaluate(() => fim));
  ok(await p.evaluate(() => fim) === 'chaves 40', 'não diz que falhou com a TV ainda restaurando');
});
caso('editar no painel uma cena feita na TV', async ({ p }) => {
  rotas['GET /api/extras/cenas'] = () => ({ cenas: [{ nome: 'Silencio', acoes: '{"acoes":[{"tipo":"volume","acao":"mudo"}]}' }], gatilhos: {}, so_se: {}, perfis: [] });
  await ir(p, 'extras');
  await p.evaluate(() => carregarCenas());
  await p.evaluate(() => [...$('listaCenas').querySelectorAll('button')].find((b) => b.textContent === 'Editar').click());
  const resumo = await p.evaluate(() => $('resumoCenaTexto').textContent);
  ok(resumo === 'Volume: Mudo', `a TV grava "mudo" sem o número de passos: o resumo não inventa ("${resumo}")`);
});

// ---------- a resposta de um botão não apaga o que está nos outros cartões ----------
const ESTADO_EXTRAS = () => ({ chaves: { DORMIR: true }, abas: {}, comPin: [], noite: { inicio: 1320, fim: 420 },
  filtro: { inicio: 1200, fim: 360, forca: 30 }, mac: '', pcIp: '', dormir: { inicio: 1320, fim: 360, teto: 20, apps: '', dias: [] }, livre: '3 GB' });
caso('recursos da TV: horário ainda não salvo e uma chave ligada', async ({ p }) => {
  let filtro = { inicio: 1200, fim: 360, forca: 30 };
  rotas['GET /api/extras/estado'] = ESTADO_EXTRAS;
  rotas['POST /api/extras/filtro'] = (c) => { filtro = c; return { ...ESTADO_EXTRAS(), filtro }; };
  await ir(p, 'extras');
  await p.evaluate(() => carregarChavesExtras());
  ok(await p.evaluate(() => $('filtroInicio').value + ' ' + $('dormirTeto').value) === '20:00 20', 'os campos começam com o que a TV tem');
  await p.evaluate(async () => {
    $('macWol').value = 'AA:BB'; $('dormirApps').value = 'com.x'; $('noiteInicio').value = '23:15';
    document.querySelector('#dormirDias input[data-dia="2"][data-campo="inicio"]').value = '21:00';
    $('filtroForca').value = '55'; $('btnFiltroExtras').click();
  });
  await ate(async () => /salvo/.test(await p.evaluate(() => $('statusFiltro').textContent)));
  const v = await p.evaluate(() => [$('macWol').value, $('dormirApps').value, $('noiteInicio').value,
    document.querySelector('#dormirDias input[data-dia="2"][data-campo="inicio"]').value, $('filtroForca').value].join(' '));
  ok(v === 'AA:BB com.x 23:15 21:00 55', `o digitado nos outros cartões continua (${v})`);
});
caso('Home Assistant: digitar um sensor e acender uma luz', async ({ p }) => {
  rotas['GET /api/extras/casa'] = () => ({ configurado: true, endereco: 'http://ha:8123', aparelhos: [{ id: 'light.sala', nome: 'Sala', estado: 'on' }] });
  await ir(p, 'extras');
  await p.evaluate(() => carregarCasa());
  await p.evaluate(() => { $('casaSensor').value = 'binary_sensor.porta'; $('listaCasa').querySelector('button').click(); });
  await ate(() => pedidos('GET /api/extras/casa').length >= 3);
  await espera(150);
  ok(await p.evaluate(() => $('casaSensor').value) === 'binary_sensor.porta', 'o sensor digitado continua');
});
caso('cenas: escolher um evento e apagar outra cena', async ({ p }) => {
  let cenas = [{ nome: 'Cinema', acoes: '[]' }, { nome: 'Velha', acoes: '[]' }];
  rotas['GET /api/extras/cenas'] = () => ({ cenas, gatilhos: {}, so_se: {}, perfis: [] });
  await ir(p, 'extras');
  await p.evaluate(() => carregarCenas());
  await p.evaluate(() => { const s = $('gatilhosLista').querySelector('select[data-evento="tv_ligou"]'); s.value = 'Cinema'; s.dispatchEvent(new Event('change', { bubbles: true })); });
  cenas = cenas.slice(0, 1);
  await p.evaluate(() => carregarCenas());
  ok(await p.evaluate(() => $('gatilhosLista').querySelector('select[data-evento="tv_ligou"]').value) === 'Cinema', 'a escolha não salva continua');
});
caso('cenas: editar uma cena com um app que saiu da TV', async ({ p }) => {
  rotas['GET /api/apps'] = () => ({ apps: [{ pacote: 'com.a', nome: 'App A' }] });
  rotas['GET /api/extras/cenas'] = () => ({ cenas: [{ nome: 'Filme', acoes: '{"acoes":[{"tipo":"abrir_app","pacote":"com.sumiu"}]}' }], gatilhos: {}, so_se: {}, perfis: [] });
  await ir(p, 'extras');
  await p.evaluate(() => carregarCenas());
  await p.evaluate(() => [...$('listaCenas').querySelectorAll('button')].find((b) => b.textContent === 'Editar').click());
  await espera(300);
  ok(/com\.sumiu/.test(await p.evaluate(() => $('acoesCena').value)), 'salvar de novo não troca o app pelo primeiro da lista');
});
caso('cenas: editar uma cena com ação que a lista não monta', async ({ p }) => {
  rotas['GET /api/extras/cenas'] = () => ({ cenas: [{ nome: 'IA', acoes: '{"acoes":[{"tipo":"o_que_estava_vendo"}]}' }], gatilhos: {}, so_se: {}, perfis: [] });
  await ir(p, 'extras');
  await p.evaluate(() => carregarCenas());
  await p.evaluate(() => [...$('listaCenas').querySelectorAll('button')].find((b) => b.textContent === 'Editar').click());
  ok(await p.evaluate(() => $('statusCena').textContent) !== '', 'diz por que não abriu');
});
caso('diário: link digitado e um Desfazer', async ({ p }) => {
  rotas['GET /api/extras/diario-tv'] = () => ({ itens: [], webhook: '', origens: ['PAINEL'], ultimo: '', passos: [] });
  await ir(p, 'extras');
  await p.evaluate(() => $('btnDiario').click()); await espera(200);
  await p.evaluate(() => { $('campoWebhook').value = 'https://casa.exemplo/x'; $('btnDiario').click(); }); await espera(250);
  ok(await p.evaluate(() => $('campoWebhook').value) === 'https://casa.exemplo/x', 'o link não salvo continua');
});
caso('agenda da família: apagar uma troca com outra pessoa escolhida', async ({ p }) => {
  await ir(p, 'extras');
  const v = await p.evaluate(() => {
    agendaFamilia = { ...agendaFamilia, perfis: [{ conta: 'a', nome: 'A' }, { conta: 'b', nome: 'B' }], entradas: [] };
    desenharAgendaFamilia(); $('agendaConta').value = 'b'; desenharAgendaFamilia(); return $('agendaConta').value;
  });
  ok(v === 'b', 'a pessoa escolhida continua');
});
const IDEIAS = () => ({ avisos: { aparelhos: [], tipos: [] }, lembretes: { palavras: 'Santos', lembretes: [{ chave: 'k', hora: '20:00', titulo: 'Jogo', canal: 'X' }] },
  mural: { compras: [], recados: [] }, aniversarios: [], radios: [], podcasts: [], simples: { apps: [], instalados: [] }, presenca: [], presencaOutras: { entidades: '', ips: '' },
  retrospectiva: { linhas: ['10 h de filme'] }, desempenho: null });
caso('Meu time: palavras digitadas e um lembrete apagado', async ({ p }) => {
  rotas['GET /api/extras/ideias/estado'] = IDEIAS;
  rotas['POST /api/extras/ideias/lembretes/apagar'] = () => ({ palavras: 'Santos', lembretes: [] });
  await ir(p, 'extras'); await p.evaluate(() => carregarIdeias());
  await p.evaluate(() => { $('palavrasMeuTime').value = 'Santos, Brasil'; $('listaLembretes').querySelector('button').click(); });
  await ate(() => p.evaluate(() => !$('listaLembretes').querySelector('button')));
  ok(await p.evaluate(() => $('palavrasMeuTime').value) === 'Santos, Brasil', 'as palavras não salvas continuam');
});
caso('semana: montar agora com a presença preenchida e não salva', async ({ p }) => {
  rotas['GET /api/extras/ideias/estado'] = IDEIAS;
  await ir(p, 'extras'); await p.evaluate(() => carregarIdeias());
  await p.evaluate(() => { $('presencaIps').value = '192.168.1.20'; $('textoSemana').textContent = ''; $('btnSemanaMontar').click(); });
  await ate(async () => /10 h/.test(await p.evaluate(() => $('textoSemana').textContent)));
  await espera(100);
  ok(await p.evaluate(() => $('presencaIps').value) === '192.168.1.20', 'a presença digitada continua');
});
caso('Cuidar de longe: escolhas não gravadas e um lembrete apagado', async ({ p }) => {
  comPinDepois('POST /api/cuidar/lembrete', { ...RESPOSTAS['/api/cuidar'], lembretes: [] });
  await ir(p, 'familia');
  await ate(() => p.evaluate(() => !!$('lembretesCuidar').querySelector('button')));
  await p.evaluate(() => { $('nomeCuidar').value = 'Bia'; $('acenderCuidar').checked = false; $('lembretesCuidar').querySelector('button').click(); });
  await darPin(p);
  await ate(() => p.evaluate(() => !$('lembretesCuidar').querySelector('button')));
  ok(await p.evaluate(() => !$('lembretesCuidar').querySelector('button')), 'o lembrete apagado sai da lista');
  const v = await p.evaluate(() => $('nomeCuidar').value + ' ' + $('acenderCuidar').checked);
  ok(v === 'Bia false', `o que não foi gravado continua (${v})`);
});
let sofyCai = true;
caso('Início: rosto da Sofy volta depois de uma falha', async ({ p }) => {
  await p.evaluate(() => carregarFaixaSofy());
  sofyCai = false;
  await p.evaluate(() => carregarFaixaSofy());
  ok(await p.evaluate(() => !$('faixaSofyRosto').hidden && !$('faixaSofy').hidden), 'o rosto aparece de novo');
}, { rotas: () => {
  sofyCai = true;
  rotas['GET /api/sofy'] = () => (sofyCai ? erro(500, { erro: 'x' }) : RESPOSTAS['/api/sofy']);
  rotas['GET /api/observer'] = () => ({ notes: [{ title: 'Oi', text: 'x', at: 1 }] });
} });
caso('Início: a volta dos 20 s não tira o foco dos atalhos', async ({ p }) => {
  rotas['GET /api/config'] = () => ({ ...(RESPOSTAS['/api/config'] || {}), atalhos: ['chave:DORMIR'] });
  rotas['GET /api/extras/estado'] = ESTADO_EXTRAS;
  await ir(p, 'inicio');
  await p.evaluate(() => desenharAtalhos());
  await p.evaluate(() => $('listaAtalhos').querySelector('input').focus());
  await p.evaluate(() => desenharAtalhos());
  ok(await p.evaluate(() => $('listaAtalhos').contains(document.activeElement)), 'o foco continua na chave');
});

caso('Início no navegador antigo (sem :has): o controle total caiu', async ({ p }) => {
  await ir(p, 'inicio');
  await ate(() => p.evaluate(() => !$('linhaPoderes').hidden));
  ok(await p.evaluate(() => $('btnReligarPoder').offsetHeight > 0), '"Religar na TV" aparece');
  ok(await p.evaluate(() => document.querySelector('#linhaPoderes [data-ir]').offsetHeight > 0), '"Ver detalhes" aparece');
}, { cssAntigo: true, contexto: { viewport: { width: 390, height: 844 } }, rotas: () => {
  rotas['GET /api/primeira/poderes'] = () => ({ dono: true, shell: false, teclas: true });
} });
caso('Início no navegador antigo (sem :has): a foto da TV no computador', async ({ p }) => {
  await ir(p, 'inicio');
  await p.evaluate(() => { $('inicioMiniatura').hidden = false; });
  ok(await p.evaluate(() => document.querySelector('.miniatura-vazia').offsetHeight) === 0, '"Abrir o controle" não fica por cima da foto');
  await p.evaluate(() => { $('inicioMiniatura').hidden = true; });
  ok(await p.evaluate(() => document.querySelector('.miniatura-vazia').offsetHeight) > 0, 'sem foto, o convite volta');
}, { cssAntigo: true });
caso('Início no celular: com o controle total ativo não sobra botão', async ({ p }) => {
  await ir(p, 'inicio');
  await ate(() => p.evaluate(() => !$('linhaPoderes').hidden));
  ok(await p.evaluate(() => document.querySelector('#linhaPoderes .botoes-linha').offsetHeight) === 0, 'a linha fica calma, sem botões');
}, { contexto: { viewport: { width: 390, height: 844 } }, rotas: () => {
  rotas['GET /api/primeira/poderes'] = () => ({ dono: true, shell: true, teclas: true });
} });
const PRESENCA = { ...IDEIAS(), presenca: ['aa'], presencaOutras: { entidades: 'person.ana', ips: '' } };
caso('presença: escolha não salva, volta à página e Salvar', async ({ p }) => {
  rotas['GET /api/extras/ideias/estado'] = () => PRESENCA;
  rotas['GET /api/extras/ideias/presenca'] = () => ({ escolhidos: ['aa'], aparelhos: [{ mac: 'aa', nome: 'A', conta: true }, { mac: 'bb', nome: 'B', conta: false }] });
  rotas['POST /api/extras/ideias/presenca'] = (c) => ({ escolhidos: c.macs, entidades: ['person.ana'], ips: [] });
  await ir(p, 'casa'); await p.evaluate(() => carregarIdeias());
  await p.evaluate(() => $('btnPresencaVer').click());
  await ate(() => p.evaluate(() => $('listaPresenca').querySelectorAll('input').length === 2));
  await p.evaluate(() => { $('listaPresenca').querySelectorAll('input')[1].click(); $('presencaIps').value = '192.168.1.20'; });
  await p.evaluate(() => carregarIdeias());
  await p.evaluate(() => $('btnPresencaSalvar').click());
  await ate(() => pedidos('POST /api/extras/ideias/presenca').length);
  const c = pedidos('POST /api/extras/ideias/presenca')[0].corpo;
  ok(c.macs.sort().join() === 'aa,bb', `o celular marcado vai no Salvar (foi ${c.macs})`);
  ok(c.ips === '192.168.1.20' && c.entidades === 'person.ana', 'o que foi digitado também');
});
caso('presença: salvar sem a TV ter dito quem conta', async ({ p }) => {
  let falha = true;
  rotas['GET /api/extras/ideias/estado'] = () => (falha ? erro(500, { erro: 'x' }) : PRESENCA);
  rotas['POST /api/extras/ideias/presenca'] = (c) => ({ escolhidos: c.macs, entidades: [], ips: [] });
  await ir(p, 'casa'); await espera(200);
  falha = false;
  await p.evaluate(() => { $('presencaIps').value = '192.168.1.20'; $('btnPresencaSalvar').click(); });
  await ate(() => pedidos('POST /api/extras/ideias/presenca').length);
  const c = pedidos('POST /api/extras/ideias/presenca')[0].corpo;
  ok(c.macs.join() === 'aa' && c.entidades === 'person.ana', `os celulares e pessoas da TV não se apagam (foi ${JSON.stringify(c)})`);
});
caso('modo simples: marcado e não salvo na volta; lista que não chegou', async ({ p }) => {
  let falha = true;
  const SIMPLES = { ...IDEIAS(), simples: { apps: ['a'], instalados: [{ pacote: 'a', nome: 'A' }, { pacote: 'b', nome: 'B' }] } };
  rotas['GET /api/extras/ideias/estado'] = () => (falha ? erro(500, { erro: 'x' }) : SIMPLES);
  rotas['POST /api/extras/ideias/simples'] = (c) => ({ apps: c.apps });
  await ir(p, 'telainicial'); await espera(200);
  await p.evaluate(() => $('btnSimplesSalvar').click()); await espera(200);
  ok(!pedidos('POST /api/extras/ideias/simples').length, 'sem a lista, Salvar não apaga a escolha da TV');
  falha = false;
  await p.evaluate(() => carregarIdeias());
  await p.evaluate(() => $('appsSimples').querySelectorAll('input')[1].click());
  await p.evaluate(() => carregarIdeias());
  ok(await p.evaluate(() => [...$('appsSimples').querySelectorAll('input:checked')].map((c) => c.value).join()) === 'a,b', 'o app marcado continua');
});
caso('ajuste fino: trocar um item manda só ele', async ({ p }) => {
  rotas['GET /api/extras/ideias/visual'] = () => erro(500, { erro: 'x' });
  rotas['POST /api/extras/ideias/visual'] = () => ({ ok: true });
  await ir(p, 'telainicial'); await espera(200);
  await p.evaluate(() => { const s = document.querySelector('[data-fino]'); s.selectedIndex = 1; s.dispatchEvent(new Event('change', { bubbles: true })); });
  await ate(() => pedidos('POST /api/extras/ideias/visual').length);
  const j = await p.evaluate((c) => lerCodigoVisual(c), pedidos('POST /api/extras/ideias/visual')[0].corpo.codigo);
  ok(!('f' in j) && Object.keys(j.a).length === 1, `a letra e os outros ajustes da TV não mudam (foi ${JSON.stringify(j)})`);
});
caso('turma do Discord: digitado e não salvo', async ({ p }) => {
  rotas['GET /api/extras/turma'] = () => ({ servidor: '1', webhook: true });
  rotas['POST /api/extras/turma'] = () => ({ servidor: '1', webhook: false });
  await ir(p, 'extras'); await p.evaluate(() => carregarTurma());
  await p.evaluate(() => { $('idTurma').value = '22'; $('webhookTurma').value = 'https://discord.com/api/webhooks/x'; });
  await p.evaluate(() => carregarTurma());
  const v = () => p.evaluate(() => $('idTurma').value + ' ' + ($('webhookTurma').value !== ''));
  ok(await v() === '22 true', `a volta à página não apaga (${await v()})`);
  await p.evaluate(() => $('btnTirarWebhookTurma').click());
  await ate(() => p.evaluate(() => $('btnTirarWebhookTurma').hidden));
  ok(await p.evaluate(() => $('idTurma').value) === '22', 'tirar o webhook não apaga o ID digitado');
});
caso('addons: aceite marcado enquanto a lista demora', async ({ p }) => {
  const s = segura();
  await ir(p, 'config'); await espera(200);
  rotas['GET /api/addons'] = () => s.espera;
  await p.evaluate(() => { carregarAddons(); $('aceiteAddons').checked = true; });
  s.solta({ addons: [], sugeridos: [], grupos: [], aceite: false }); await espera(200);
  ok(await p.evaluate(() => $('aceiteAddons').checked), 'o aceite da pessoa continua');
});
caso('agenda da família: troca feita na TV com o painel aberto', async ({ p }) => {
  const naTv = { max: 12, perfis: [{ conta: 'a', nome: 'Ana' }], entradas: [{ conta: 'a', nome: 'Ana', dias: 127, min: 480 }] };
  rotas['GET /api/extras/agenda-familia'] = () => JSON.parse(JSON.stringify(naTv));
  comPinDepois('POST /api/extras/agenda-familia', { total: 3 });
  await ir(p, 'familia');
  await ate(() => p.evaluate(() => !!$('listaAgendaFamilia').querySelector('button')));
  naTv.entradas.push({ conta: 'a', nome: 'Ana', dias: 62, min: 600 });
  await p.evaluate(() => $('formAgendaFamilia').requestSubmit());
  await darPin(p);
  const n = pedidos('POST /api/extras/agenda-familia').pop().corpo.entradas.length;
  ok(n === 3, `a troca da TV fica junto da nova (foram ${n})`);
});
caso('Cuidar de longe: escolha não gravada na volta, e gravar sem ter lido a TV', async ({ p }) => {
  let falha = true;
  rotas['GET /api/cuidar'] = () => (falha ? erro(500, { erro: 'x' }) : RESPOSTAS['/api/cuidar']);
  rotas['POST /api/cuidar'] = () => RESPOSTAS['/api/cuidar'];
  await ir(p, 'familia'); await espera(200);
  await p.evaluate(() => $('btnGravarCuidar').click()); await espera(200);
  ok(!pedidos('POST /api/cuidar').length, 'sem as escolhas da TV, Gravar não apaga tudo');
  falha = false;
  await p.evaluate(() => $('btnGravarCuidar').click());
  await ate(() => p.evaluate(() => $('aparelhosCuidar').querySelectorAll('input').length === 2));
  await p.evaluate(() => $('aparelhosCuidar').querySelectorAll('input')[1].click());
  await ir(p, 'inicio'); await ir(p, 'familia'); await espera(200);
  ok(await p.evaluate(() => $('aparelhosCuidar').querySelectorAll('input')[1].checked), 'o celular marcado continua');
});
caso('objetivos: o clique diz como a pessoa quer que fique', async ({ p }) => {
  rotas['POST /api/config'] = () => erro(500, { erro: 'x' });
  await ir(p, 'ajustes');
  await p.evaluate(() => desenharObjetivos({ objetivo: null }));
  await p.evaluate(() => document.querySelector('#objetivos .objetivo').click());
  await ate(() => pedidos('POST /api/config').length);
  ok(pedidos('POST /api/config')[0].corpo.ligado === true, 'ligar vai como ligar, mesmo se a TV já ligou');
});
caso('certificado: nome digitado e não gerado', async ({ p }) => {
  rotas['GET /api/certificado'] = () => ({ nome: 'tv', pronto: false });
  await ir(p, 'extras'); await p.evaluate(() => carregarCertificado());
  await p.evaluate(() => { $('nomeCertificado').value = 'tv-sala'; $('nomeCertificado').blur(); });
  await p.evaluate(() => carregarCertificado());
  ok(await p.evaluate(() => $('nomeCertificado').value) === 'tv-sala', 'o nome continua');
});
caso('plugins e empréstimo: a lista velha chega depois da nova', async ({ p }) => {
  const t = { fundos: 'F', icones: 'I', cartoes: 'C', botoes: 'B', descobrir: 'D', ligado: 'on', desligado: 'off' };
  const plug = (nome) => ({ textos: t, fundos: [], icones: [], cartoes: [{ nome, pacote: 'x', ligado: true }], botoes: [], vitrine: [] });
  const app = (nome) => ({ modo: 'SEMPRE', rodando: true, parado: 'NAO', apps: [{ nome, pacote: 'x', permitido: true, total: false }] });
  await ir(p, 'extras'); await espera(200);
  for (const [rota, fn, lista, dado] of [['plugins', 'carregarPlugins', 'listaPlugins', plug], ['shizuku', 'carregarEmprestimo', 'listaEmprestimo', app], ['dono', 'carregarDono', 'listaDono', app]]) {
    const s = segura(); let vez = 0;
    rotas['GET /api/' + rota] = () => (++vez === 1 ? s.espera : dado('NOVO'));
    await p.evaluate((f) => { window[f] ? window[f]() : eval(f + '()'); }, fn);
    await ate(() => vez === 1);
    await p.evaluate((f) => { window[f](); }, fn);
    await ate(() => p.evaluate((l) => /NOVO/.test($(l).textContent), lista));
    s.solta(dado('VELHO')); await espera(200);
    ok(await p.evaluate((l) => /NOVO/.test($(l).textContent), lista), rota + ': fica a lista nova');
  }
});

caso('leitura velha chega depois da troca: a tela fica com o que foi gravado', async ({ p }) => {
  const cfg = (v) => ({ temas: [], confirmacoes: { liberarTudo: false, acoes: [] }, altoContraste: v });
  let s = segura();
  await ir(p, 'telainicial'); await espera(200);
  rotas['GET /api/config'] = () => s.espera;
  rotas['POST /api/config'] = () => cfg(true);
  await p.evaluate(() => { carregarConfig(); });
  await p.evaluate(() => gravarConfig({ campo: 'altoContraste', valor: true }, 'ok'));
  s.solta(cfg(false)); await espera(200);
  ok(await p.evaluate(() => $('cfgAltoContraste').checked), 'Configurações');
  s = segura();
  const noite = (ligado) => ({ temSenha: true, ligado, minutoDoDia: 210, copias: [], nas: [], nuvens: [], destino: '' });
  await ir(p, 'backup'); await espera(200);
  rotas['GET /api/backup/noturno'] = () => s.espera;
  rotas['POST /api/backup/noturno/config'] = () => noite(true);
  await p.evaluate(() => { carregarNoturno(); });
  await p.evaluate(() => gravarNoturno({ ligado: true }, 'ok'));
  s.solta(noite(false)); await espera(200);
  ok(await p.evaluate(() => $('chkNoturnoLigado').checked), 'backup noturno');
  s = segura();
  const rot = (ligado) => ({ endereco: 'r', chave: 'x', certificado: 'y', ligado, avisoNovos: false, pronto: false });
  rotas['GET /api/roteador'] = () => s.espera;
  rotas['POST /api/roteador/config'] = () => rot(true);
  await p.evaluate(() => { carregarRoteador(); });
  await p.evaluate(() => salvarRoteador({ ligado: true }));
  s.solta(rot(false)); await espera(200);
  ok(await p.evaluate(() => $('chkRoteadorLigado').checked), 'roteador');
  s = segura();
  rotas['GET /api/tv/autodesligar'] = () => ({ opcoes: [0, 60], minutos: 0 });
  await p.evaluate(() => carregarAutoDesligar());
  rotas['GET /api/tv/autodesligar'] = () => s.espera;
  rotas['POST /api/tv/autodesligar'] = () => ({ minutos: 60 });
  await p.evaluate(() => { carregarAutoDesligar(); $('autoDesligar').value = '60'; $('autoDesligar').dispatchEvent(new Event('change')); });
  await espera(150); s.solta({ opcoes: [0, 60], minutos: 0 }); await espera(200);
  ok(await p.evaluate(() => $('autoDesligar').value) === '60', 'desligar sozinha');
});
caso('digitado e não salvo: endereço do clima e chave do AdGuard', async ({ p }) => {
  const fixo = { fixo: { cep: '01001000', numero: '1', descricao: 'x' }, usado: null };
  rotas['GET /api/clima'] = () => fixo;
  await ir(p, 'rede'); await espera(200);
  await p.evaluate(() => carregarClima());
  ok(await p.evaluate(() => $('cepClima').value) === '01001000', 'o endereço da TV aparece');
  await p.evaluate(() => { $('cepClima').value = '20040002'; $('campoChaveAdGuard').value = 'abc'; });
  await p.evaluate(() => Promise.all([carregarClima(), carregarAdGuard()]));
  ok(await p.evaluate(() => $('cepClima').value) === '20040002', 'o CEP digitado fica');
  ok(await p.evaluate(() => $('campoChaveAdGuard').value) === 'abc', 'a chave digitada fica');
  rotas['POST /api/clima'] = () => ({ fixo: null, usado: null });
  await p.evaluate(() => $('btnClimaAuto').click()); await espera(200);
  ok(await p.evaluate(() => $('cepClima').value) === '', 'apagar o endereço limpa o campo');
});

// Voltar a uma página lê a lista de novo com a antiga ainda na tela. A pessoa toca antes dessa leitura chegar: o que a TV
// respondeu ao toque é o mais novo, e a leitura velha não pode desenhar por cima.
/** [antes]/[depois]: a resposta da TV; [tocar]: o que a pessoa faz; [certo]: a tela com o que foi gravado. */
const voltaETroca = (nome, aba, get, post, antes, depois, tocar, certo) => caso('leitura velha depois do toque: ' + nome, async ({ p }) => {
  rotas['GET ' + get] = () => antes; rotas['POST ' + post] = () => depois;
  await ir(p, aba); await espera(200);
  await ir(p, 'inicio');
  const s = segura(); let presa = false;
  rotas['GET ' + get] = () => { presa = true; return s.espera; };
  await ir(p, aba);
  await ate(() => presa);
  const n = pedidos('POST ' + post).length;
  await p.evaluate(tocar);
  ok(await ate(() => pedidos('POST ' + post).length > n), 'o toque foi para a TV');
  await espera(200);
  ok(await p.evaluate(certo), 'a tela mostra o que foi gravado');
  s.solta(antes); await espera(250);
  ok(await p.evaluate(certo), 'e continua depois da leitura velha');
});
const ROTINA = (ativa) => ({ rotinas: [{ id: 1, hora: '07:00', dias: 127, acao: 'ligar', pacote: '', ocioso: 0, ativa, cena: '' }], cenas: [] });
voltaETroca('despertador', 'casa', '/api/alarms', '/api/alarms', ALARMES, { ...ALARMES, alarmes: ALARMES.alarmes.map((a) => ({ ...a, ativo: false })) },
  () => document.querySelector('#listaAlarmes input[type=checkbox]').click(), () => !document.querySelector('#listaAlarmes input[type=checkbox]').checked);
voltaETroca('rotinas', 'casa', '/api/routines', '/api/routines', ROTINA(true), ROTINA(false),
  () => document.querySelector('#listaRotinas input[type=checkbox]').click(), () => !document.querySelector('#listaRotinas input[type=checkbox]').checked);
const FAMILIA = (acceptVideos) => ({ on: true, link: 'https://x/f', plan: true, videoPlan: true, tvsPlan: true, acceptVideos, tvs: false, expiryDays: 0, expiryOptions: [0, 7, 30], videos: [] });
voltaETroca('família conectada', 'familia', '/api/family-link', '/api/family-link/videos', FAMILIA(false), FAMILIA(true),
  () => $('famcAceitarVideos').click(), () => $('famcAceitarVideos').checked);
voltaETroca('mural', 'familia', '/api/extras/ideias/estado', '/api/extras/ideias/mural', IDEIAS(), { compras: ['leite'], recados: [], lidos: [] },
  () => { $('textoMural').value = 'leite'; $('formMural').requestSubmit(); }, () => /leite/.test($('itensMural').textContent));
voltaETroca('aniversários', 'familia', '/api/extras/ideias/estado', '/api/extras/ideias/aniversarios', IDEIAS(), { lista: [{ nome: 'Bia', dia: 2, mes: 3 }] },
  () => { $('nomeAniversario').value = 'Bia'; $('dataAniversario').value = '2000-03-02'; $('formAniversario').requestSubmit(); }, () => /Bia/.test($('itensAniversarios').textContent));
voltaETroca('ícones da tela inicial', 'telainicial', '/api/extras/icons', '/api/extras/icons',
  { styles: [{ id: 'a', name: 'A' }, { id: 'b', name: 'B' }], set: 'a', types: [] }, { styles: [{ id: 'a', name: 'A' }, { id: 'b', name: 'B' }], set: 'b', types: [] },
  () => { $('cfgConjuntoIcones').value = 'b'; $('cfgConjuntoIcones').onchange(); }, () => $('cfgConjuntoIcones').value === 'b');
voltaETroca('memória da Sofy', 'sofy', '/api/sofy/memory', '/api/sofy/memory/forget', { items: [{ id: 'use', count: 18 }] }, { items: [{ id: 'use', count: 0 }] },
  () => { document.querySelector('#listaMemoriaSofy button').click(); $('btnOkModal').click(); }, () => document.querySelector('#listaMemoriaSofy button').disabled);
voltaETroca('Cuidar de longe', 'controle', '/api/cuidar', '/api/cuidar/lembrete', { ...RESPOSTAS['/api/cuidar'], lembretes: [{ id: 7, hora: 8, minuto: 0, texto: 'Remédio' }], lembretesHoje: [] },
  { ...RESPOSTAS['/api/cuidar'], lembretes: [], lembretesHoje: [] },
  () => document.querySelector('#lembretesCuidar button').click(), () => !/Remédio/.test($('lembretesCuidar').textContent));
const EXTRAS_ESTADO = (v) => ({ chaves: { OUTRA_CHAVE: v }, abas: {}, comPin: [], dono: true, filtro: { inicio: 0, fim: 0, forca: 1 }, dormir: { inicio: 0, fim: 0, teto: 0, apps: '', dias: [] }, livre: '1 GB' });
voltaETroca('uma chave de Avançado', 'loja', '/api/extras/estado', '/api/extras/chave', EXTRAS_ESTADO(false), EXTRAS_ESTADO(true),
  () => document.querySelector('#chavesExtras input').click(), () => document.querySelector('#chavesExtras input').checked);
caso('presença: o estado da TV não veio, a lista de aparelhos veio, e Salvar', async ({ p }) => {
  let falha = true;
  rotas['GET /api/extras/ideias/estado'] = () => (falha ? erro(500, { erro: 'x' }) : PRESENCA);
  rotas['GET /api/extras/ideias/presenca'] = () => ({ escolhidos: ['aa'], aparelhos: [{ mac: 'aa', nome: 'A', conta: true }, { mac: 'bb', nome: 'B', conta: false }] });
  rotas['POST /api/extras/ideias/presenca'] = (c) => ({ escolhidos: c.macs, entidades: [], ips: [] });
  await ir(p, 'casa'); await espera(200);
  await p.evaluate(() => $('btnPresencaVer').click());
  await ate(() => p.evaluate(() => $('listaPresenca').querySelectorAll('input').length === 2));
  falha = false;
  await p.evaluate(() => { $('listaPresenca').querySelectorAll('input')[1].click(); $('btnPresencaSalvar').click(); });
  await ate(() => pedidos('POST /api/extras/ideias/presenca').length);
  const c = pedidos('POST /api/extras/ideias/presenca')[0].corpo;
  ok(c.entidades === 'person.ana', `as pessoas do Home Assistant não se apagam (foi ${JSON.stringify(c)})`);
  ok([...c.macs].sort().join() === 'aa,bb', 'e o aparelho marcado vai junto');
});

// ---------- roda ----------
const so = opcao('--so');
const [parte, partes] = (opcao('--parte') || '1/1').split('/').map(Number);   // --parte 1/3: um terço dos casos (rodar os três ao mesmo tempo)
for (const [i, c] of casos.entries()) {
  if ((so && !c.nome.includes(so)) || i % partes !== parte - 1) continue;
  casoAtual = c.nome;
  console.log(c.nome);
  rotas = {}; chamadas = []; cssAntigo = !!c.cssAntigo;
  if (c.rotas) c.rotas();
  const ctx = await navegador.newContext({ viewport: { width: 1280, height: 900 }, serviceWorkers: 'block', locale: 'pt-BR', ...c.contexto });
  const p = await ctx.newPage();
  const erros = [];
  p.on('pageerror', (e) => erros.push(e.message));
  if (c.inicio) await p.addInitScript(c.inicio);
  try {
    await p.goto(BASE + (c.hash || ''));
    await p.waitForFunction((t) => !document.getElementById(t).hidden, c.tela || 'telaPainel');
    await espera(200);
    await c.fazer({ p, ctx });
    ok(!erros.length, 'sem erro de script' + (erros.length ? ': ' + erros.join(' | ').slice(0, 200) : ''));
  } catch (e) { ok(false, 'parou: ' + e.message.split('\n')[0]); }
  await ctx.close();
}
await navegador.close();
servidor.closeAllConnections();
servidor.close();
console.log(falhas.length ? `\n${falhas.length} falha(s):\n- ${falhas.join('\n- ')}` : '\nTudo certo.');
process.exit(falhas.length ? 1 : 0);
