// Caça de 04/12/2026: o painel web com a TV falhando no meio do uso. Entra com a TV no ar e depois passa por TODAS as
// páginas com a TV respondendo de 4 jeitos ruins:
//   - vazio: JSON {} (TV de outra versão, rota sem os campos que a página espera);
//   - 500: erro da TV;
//   - html: 200 com uma página HTML (roteador ou portal no meio do caminho);
//   - cai: a conexão cai sem resposta (TV desligada, Wi-Fi caiu).
// Nenhuma página pode ficar muda: o chamar() e o textoErro() do app.js transformam falha de rede e resposta HTML em
// frase no status da página; um erro de script que escapar disso (campo faltando) tem de acender a faixa
// #faixaErroTela ("A TV respondeu de um jeito que esta tela não esperava"). Erro sem a faixa = defeito.
// Uso: node scripts/panel-tv-drops.mjs [--chrome /caminho]  (sai 1 se algo falhou). No CI: painel.yml.
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
let pw;
try { pw = require('playwright'); } catch { pw = require('playwright-core'); }
const RAIZ = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const PAINEL = path.join(RAIZ, 'app/src/main/assets/painel');
const args = process.argv.slice(2);
const chrome = args.includes('--chrome') ? args[args.indexOf('--chrome') + 1] : null;
const TIPOS = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png',
  '.woff2': 'font/woff2', '.webmanifest': 'application/manifest+json', '.txt': 'text/plain' };

let modo = 'vazio';
const servidor = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
  if (url.pathname.startsWith('/api/')) {
    // A sessão continua valendo: só o resto da TV falha.
    if (url.pathname === '/api/estado') { res.writeHead(200, { 'Content-Type': 'application/json' }); res.end(JSON.stringify({ logado: true, aparelho: 'TV de teste' })); return; }
    if (modo === 'cai') { req.socket.destroy(); return; }
    if (modo === '500') { res.writeHead(500, { 'Content-Type': 'text/plain' }); res.end('erro'); return; }
    if (modo === 'html') { res.writeHead(200, { 'Content-Type': 'text/html' }); res.end('<html><body>roteador</body></html>'); return; }
    res.writeHead(200, { 'Content-Type': 'application/json' }); res.end('{}');
    return;
  }
  const nome = url.pathname === '/' ? 'index.html' : url.pathname.slice(1);
  const arq = path.join(PAINEL, path.normalize(nome).replace(/^(\.\.[/\\])+/, ''));
  if (!arq.startsWith(PAINEL) || !fs.existsSync(arq) || fs.statSync(arq).isDirectory()) { res.writeHead(404); res.end(); return; }
  res.writeHead(200, { 'Content-Type': TIPOS[path.extname(arq)] || 'application/octet-stream' });
  fs.createReadStream(arq).pipe(res);
});
await new Promise((r) => servidor.listen(0, '127.0.0.1', r));
const BASE = `http://127.0.0.1:${servidor.address().port}/`;
const navegador = await pw.chromium.launch(chrome ? { executablePath: chrome } : (process.env.CI ? { channel: 'chrome' } : {}));
const falhas = [];
const avisos = new Set();
let conferidas = 0;
for (const m of ['vazio', '500', 'html', 'cai']) {
  for (const v of [{ nome: 'computador', viewport: { width: 1280, height: 800 } }, { nome: 'celular', viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true }]) {
    modo = 'vazio';
    const ctx = await navegador.newContext({ ...v, locale: 'pt-BR', serviceWorkers: 'block' });
    const page = await ctx.newPage();
    let atual = '(entrada)';
    const vistos = new Set();
    let daPagina = [];
    page.on('pageerror', (e) => daPagina.push(`${e.name}: ${e.message} @ ${(e.stack || '').split('\n')[1]?.trim()}`));
    await page.goto(BASE, { waitUntil: 'load' });
    await page.waitForFunction(() => !document.getElementById('telaPainel').hidden, null, { timeout: 15000 });
    modo = m;   // a TV começa a falhar com o painel já aberto
    const paginas = await page.evaluate(() => Object.keys(PAGINAS));
    for (const p of paginas) {
      atual = p;
      daPagina = [];
      await page.evaluate(() => { const f = document.getElementById('faixaErroTela'); if (f) f.hidden = true; });
      await page.evaluate((n) => mudarAba(n, false), p);
      await page.waitForTimeout(400);
      conferidas++;
      if (!daPagina.length) continue;
      const avisou = await page.evaluate(() => { const f = document.getElementById('faixaErroTela');
        return !!f && !f.hidden && !!document.getElementById('faixaErroTexto').textContent.trim(); });
      for (const e of daPagina) {
        const k = `${m}/${v.nome}/${atual}: ${e}`.slice(0, 260);
        if (avisou) avisos.add(e.slice(0, 160));
        else if (!vistos.has(k)) { vistos.add(k); falhas.push('sem aviso: ' + k); }
      }
    }
    await ctx.close();
  }
}
await navegador.close();
servidor.close();
const linhas = ['## Painel com a TV falhando no meio', '', `${conferidas} páginas conferidas (vazio, 500, html, cai × computador e celular).`, ''];
if (falhas.length) linhas.push(`### ${falhas.length} página(s) muda(s) depois de um erro de script`, '', ...falhas.slice(0, 100).map((f) => '- ' + f), '');
else linhas.push('Nenhuma página ficou muda.', '');
if (avisos.size) linhas.push('### Erros com a faixa de aviso acesa (resposta sem um campo; não reprovam)', '', ...[...avisos].slice(0, 40).map((a) => '- ' + a));
const relatorio = linhas.join('\n');
console.log(relatorio);
if (process.env.GITHUB_STEP_SUMMARY) fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, relatorio + '\n');
process.exit(falhas.length ? 1 : 0);
