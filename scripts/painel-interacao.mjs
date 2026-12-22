// Painel web em Chromium contra uma TV de mentira que MUDA de comportamento: PIN pedido, PIN cancelado,
// PIN errado e sessão caída (401). Confere o que o navegador-estático (painel-navegador.mjs) não vê:
//   1. #1662: PIN cancelado na chave do MCP não apaga a chave que a pessoa colou;
//   2. #1659: "Copiar" do endereço da IA avisa quando a cópia falha (e quando dá certo);
//   3. PIN errado: o quadro fica aberto com a mensagem; sessão caída: volta para a tela de entrar;
//   5. a aba Rede com resposta sem o formato esperado mostra o aviso padrão, sem erro de script;
//   4. toda página abre sem erro de script e todo botão visível reage (mexe na tela, numa chamada ou no foco).
// Uso: node scripts/painel-interacao.mjs [--chrome /caminho]   (sai 1 se algo falhou)
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
let pw;
try { pw = require('playwright'); } catch { pw = require('playwright-core'); }
const PAINEL = path.join(path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..'), 'app/src/main/assets/painel');
const args = process.argv.slice(2);
const chrome = args.includes('--chrome') ? args[args.indexOf('--chrome') + 1] : undefined;

const TIPOS = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png',
  '.woff2': 'font/woff2', '.webmanifest': 'application/manifest+json', '.txt': 'text/plain' };
const RESP = {
  '/api/estado': { logado: true, aparelho: 'TV de teste', naTela: 'Tela inicial' },
  '/api/apps': { apps: [{ pacote: 'com.exemplo.video', nome: 'Vídeo', oculto: false, sistema: false }] },
  '/api/tvs': { tvs: [] },
  '/api/papeis': { convites: [] },
  '/api/mcp': { ligado: true, rede: false, endereco: 'https://onetv-teste.exemplo.ts.net/mcp', atalhos: '', passo: { titulo: 'Pronto', texto: 'Tudo certo.', qr: false } },
  '/api/mcp/config': null,
  '/api/sofy': { clips: {}, versao: 1 },
  '/api/backup/automaticos': { copias: [], proxima: '' },
  '/api/fotos': { fotos: [] },
  '/api/videos': { videos: [] },
  '/api/perfil': { contas: [] },
  '/api/plugins': { textos: {}, fundos: [], icones: [], cartoes: [], botoes: [], vitrine: [] },
  '/api/shizuku': { modo: 'DESLIGADO', parado: 'NAO', rodando: false, apps: [] },
  '/api/dono': { parado: 'NAO', apps: [] },
  '/api/addons': { addons: [], sugeridos: [], grupos: [] },
};
RESP['/api/mcp/config'] = RESP['/api/mcp'];
// Seção 8: a TV de mentira com LISTAS CHEIAS, para os botões de cada item existirem (organizar arquivo, transmitir foto, perfis, convites...).
const RICO = {
  '/api/arquivos': { caminho: '', livre: 5e9, total: 8e9, cortado: false, itens: [{ nome: 'Fotos', pasta: true }, { nome: 'Filmes', pasta: true }, { nome: 'filme.mp4', pasta: false, tamanho: 1234567 }, { nome: 'nota.txt', pasta: false, tamanho: 120 }, { nome: 'musica.mp3', pasta: false, tamanho: 4000 }, { nome: 'foto.jpg', pasta: false, tamanho: 9000 }] },
  '/api/fotos': { fotos: [{ nome: 'a.jpg' }, { nome: 'b.jpg' }] },
  '/api/videos': { videos: [{ nome: 'v.mp4', tamanho: 1000 }] },
  '/api/perfil': { google: true, podeCriar: true, contas: [{ conta: 'ana@exemplo.com', nome: 'Ana', foto: '', manual: false, local: false }, { conta: 'p-ana-x7k2', nome: '', mostrar: 'Pessoa', foto: '', manual: false, local: true }] },
  '/api/tvs': { tvs: [{ id: 't1', nome: 'TV do quarto', url: 'http://192.0.2.9:8080' }] },
  '/api/papeis': { convites: [{ id: 'c1', papel: 'convidado', criado: 1700000000000, vence: 1900000000000 }] },
};
const modo = { pin: 'ok', sessao: true, resp: 'normal', rico: false };   // resp: normal | vazio ({}) | nulo (null) | e500 | lento (6 s) | trava (corpo pela metade, nunca termina)
const abertos = {};   // modo trava: pedidos ainda pendurados, por caminho   // pin: ok | pedir | errado
const chamadas = [];
const servidor = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
  if (url.pathname.startsWith('/api/')) {
    let corpo = '';
    req.on('data', (d) => { corpo += d; });
    req.on('end', () => {
      chamadas.push(`${req.method} ${url.pathname}`);
      const json = (st, o) => { res.writeHead(st, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(o)); };
      if (url.pathname === '/api/eventos') { res.writeHead(204); res.end(); return; }
      if (!modo.sessao && url.pathname !== '/api/estado') return json(401, { erro: 'sessao' });
      if (url.pathname === '/api/confirmar') return modo.pin === 'errado' ? json(401, { erro: 'PIN errado', restantes: 2 }) : json(200, { ok: true });
      if (req.method === 'POST' && modo.pin !== 'ok') return json(403, { precisaPin: true, erro: 'PIN' });
      if (modo.resp === 'e500' && url.pathname !== '/api/estado') return json(500, { erro: 'falha interna' });
      if (modo.resp === 'vazio' && url.pathname !== '/api/estado') return json(200, {});
      if (modo.resp === 'nulo' && url.pathname !== '/api/estado') { res.writeHead(200, { 'Content-Type': 'application/json' }); res.end('null'); return; }
      if (modo.resp === 'trava' && url.pathname !== '/api/estado') {   // manda o cabeçalho e para no meio do corpo, sem fechar
        abertos[url.pathname] = (abertos[url.pathname] || 0) + 1;
        res.on('close', () => { abertos[url.pathname]--; });
        res.writeHead(200, { 'Content-Type': 'application/json' }); res.write('{"x":'); return;
      }
      if (modo.resp === 'lento' && url.pathname !== '/api/estado') return void setTimeout(() => json(200, (modo.rico && RICO[url.pathname]) || RESP[url.pathname] || {}), 6000);
      json(200, (modo.rico && RICO[url.pathname]) || RESP[url.pathname] || {});
    });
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

const falhas = [];
const ok = (cond, msg) => { if (!cond) { falhas.push(msg); console.log('FALHOU:', msg); } else console.log('ok:', msg); };

const navegador = await pw.chromium.launch(chrome ? { executablePath: chrome } : (process.env.CI ? { channel: 'chrome' } : {}));
async function nova(extra = {}) {
  const ctx = await navegador.newContext({ viewport: { width: 1280, height: 800 }, ...extra });
  const p = await ctx.newPage();
  const erros = [];
  await p.addInitScript(() => addEventListener('unhandledrejection', (e) => console.error('promessa sem tratamento: ' + ((e.reason && e.reason.message) || e.reason))));   // o Chromium não conta isso como pageerror: um botão que quebra depois de um await passava batido
  p.on('pageerror', (e) => erros.push(`${e.name}: ${e.message} @ ${(e.stack || '').split('\n')[1]?.trim() || ''}`));
  p.on('console', (m) => { if (m.type() === 'error' && !/Failed to load resource/.test(m.text())) erros.push(`console: ${m.text()}`); });
  return { ctx, p, erros };
}
const grave = () => true;   // qualquer erro de script falha: a TV de mentira manda dados completos
const ir = async (p, aba) => { await p.evaluate((a) => mudarAba(a, false), aba); await p.waitForTimeout(250); };
const aviso = (p) => p.evaluate(() => [...document.querySelectorAll('.aviso-flutuante, #avisos *, [role=status]')].map((e) => e.textContent).join('|'));

const SO_7 = process.argv.includes('--so-7');   // só a seção 7
let varrer;   // definido na seção 7, usado também na 8
const SO_RESPOSTAS = process.argv.includes('--so-respostas');   // só a seção 6 (rápido, para consertar)
if (!SO_RESPOSTAS) {
// ---- 1. #1662: PIN cancelado não apaga a chave do MCP ----
{
  modo.pin = 'pedir'; modo.sessao = true;
  const { ctx, p, erros } = await nova();
  await p.goto(BASE); await p.waitForTimeout(500);
  await ir(p, 'remoto');
  await p.evaluate(() => { const d = $('campoChaveMcp').closest('details'); if (d) d.open = true; });
  await p.fill('#campoChaveMcp', 'tskey-auth-teste');
  const abrir = async () => { await p.click('#formMcp button[type=submit]'); await p.waitForSelector('#modal:not([hidden])'); };
  const pedePin = async () => { await p.click('#btnOkModal'); await p.waitForSelector('#pinModal:not([hidden])', { timeout: 3000 }); };
  // PIN cancelado
  await abrir(); await pedePin();
  await p.click('#btnCancelarModal'); await p.waitForTimeout(200);
  ok(!(await p.isVisible('#modal')), 'PIN cancelado: o quadro fecha');
  ok(await p.inputValue('#campoChaveMcp') === 'tskey-auth-teste', '#1662 PIN cancelado: a chave colada continua no campo');
  // PIN errado: quadro fica aberto com mensagem
  modo.pin = 'errado';
  await abrir(); await pedePin();
  await p.fill('#pinModal', '111111'); await p.click('#btnOkModal'); await p.waitForTimeout(400);
  ok(await p.isVisible('#modal') && /PIN/.test(await p.textContent('#erroModal')), 'PIN errado: quadro aberto com a mensagem');
  ok(await p.inputValue('#campoChaveMcp') === 'tskey-auth-teste', 'PIN errado: a chave continua no campo');
  await p.click('#btnCancelarModal');
  // PIN certo
  modo.pin = 'pedir';
  await abrir(); await pedePin();
  modo.pin = 'ok';
  await p.fill('#pinModal', '000000'); await p.click('#btnOkModal'); await p.waitForTimeout(500);
  ok(!(await p.isVisible('#modal')) && await p.inputValue('#campoChaveMcp') === '', 'PIN certo: quadro fecha e o campo é limpo');
  ok(!erros.some(grave), `1: sem erro de script grave (${erros.join('; ')})`);
  await ctx.close();
}

// ---- 2. #1659: Copiar da IA ----
for (const [rotulo, clip] of [['sem clipboard nem execCommand', 'falha'], ['com clipboard', 'ok']]) {
  modo.pin = 'ok';
  const { ctx, p, erros } = await nova();
  await p.addInitScript((c) => {
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: () => (c === 'ok' ? Promise.resolve() : Promise.reject(new Error('negado'))) }, configurable: true });
    if (c === 'falha') document.execCommand = () => false;
  }, clip);
  await p.goto(BASE); await p.waitForTimeout(500);
  await ir(p, 'remoto');
  if (await p.isVisible('#iaCopiar')) {
    await p.evaluate(() => { window.__avisos = []; const o = window.aviso; window.aviso = (t, k) => { window.__avisos.push(t + '|' + (k || '')); return o(t, k); }; });
    await p.click('#iaCopiar'); await p.waitForTimeout(300);
    const av = await p.evaluate(() => window.__avisos.join(';'));
    const txt = await p.textContent('#iaCopiar');
    if (clip === 'falha') ok(/Não deu para copiar/.test(av), `#1659 ${rotulo}: avisa que não copiou (${av})`);
    else ok(!/Não deu para copiar/.test(av), `#1659 ${rotulo}: não avisa erro (botão: ${txt.trim()})`);
  } else ok(false, '#iaCopiar não visível na página remoto');
  ok(!erros.some(grave), `2 ${rotulo}: sem erro de script grave (${erros.join('; ')})`);
  await ctx.close();
}

// ---- 3. sessão caída ----
{
  modo.pin = 'ok'; modo.sessao = true;
  const { ctx, p, erros } = await nova();
  await p.goto(BASE); await p.waitForTimeout(500);
  modo.sessao = false;
  await ir(p, 'remoto'); await ir(p, 'apps'); await p.waitForTimeout(500);
  const vis = await p.evaluate(() => { const e = document.getElementById('campoPin'); return !!(e && e.offsetParent); });
  ok(vis, 'sessão caída (401): volta para a tela de entrar com o campo de PIN');
  ok(!erros.some((e) => /ReferenceError|SyntaxError/.test(e)), `3: sem erro de script grave (${erros.join('; ')})`);
  modo.sessao = true;
  await ctx.close();
}

// ---- 5. TV que responde a rede sem medições no formato esperado ({}), como uma versão diferente faria ----
{
  modo.pin = 'ok'; modo.sessao = true;
  const { ctx, p, erros } = await nova();
  await p.goto(BASE); await p.waitForTimeout(500);
  await ir(p, 'rede'); await p.waitForTimeout(400);
  const msg = await p.evaluate(() => document.getElementById('statusRede')?.textContent || '');
  ok(!erros.some((e) => /TypeError/.test(e)), `5: rede com resposta incompleta não dá erro de script (${erros.join('; ')})`);
  ok(/não esperava|did not expect|recarregue|reload/i.test(msg), `5: rede com resposta incompleta mostra o aviso padrão (“${msg.slice(0, 60)}”)`);
  await ctx.close();
}

// ---- 4. todas as páginas: erro de script e botão sem reação ----
{
  modo.pin = 'ok'; modo.sessao = true;
  const { ctx, p, erros } = await nova();
  await p.goto(BASE); await p.waitForTimeout(600);
  const paginas = await p.evaluate(() => Object.keys(PAGINAS));
  const mudos = [];
  for (const pg of paginas) {
    await ir(p, pg);
    const n = await p.evaluate(() => [...document.querySelectorAll('button')].filter((b) => b.offsetParent && !b.disabled).length);
    for (let i = 0; i < n; i++) {
      const info = await p.evaluate((i) => {
        const bs = [...document.querySelectorAll('button')].filter((b) => b.offsetParent && !b.disabled);
        const b = bs[i]; if (!b) return null;
        if (b.getAttribute('role') === 'tab' && b.getAttribute('aria-selected') === 'true') return { pular: true };   // aba que já está aberta: clicar nela não muda nada, de propósito (antes passava ou falhava ao acaso, conforme a TV de mentira atualizava a página)
        if (b.type === 'submit' || /sair|desligar|reiniciar|apagar|limpar|esquecer|remover|excluir/i.test(b.textContent)) return { pular: true };
        return { nome: (b.getAttribute('aria-label') || b.textContent || b.id).trim().slice(0, 40), id: b.id };
      }, i);
      if (!info || info.pular) continue;
      const antes = chamadas.length;
      const html = await p.evaluate(() => [document.body.innerHTML.length, location.hash, document.activeElement?.id, Math.round(scrollY), document.querySelectorAll('dialog[open]').length, [...document.querySelectorAll('[aria-current],.atual,[aria-expanded=true],[aria-selected=true]')].map((e) => e.id || e.dataset.painel || e.textContent.trim().slice(0, 12)).join('+'), [...document.querySelectorAll('[role=tabpanel]')].filter((e) => !e.hidden).map((e) => e.id).join('+')].join('|'));
      await p.evaluate((i) => [...document.querySelectorAll('button')].filter((b) => b.offsetParent && !b.disabled)[i]?.click(), i);
      await p.waitForTimeout(120);
      const depois = await p.evaluate(() => [document.body.innerHTML.length, location.hash, document.activeElement?.id, Math.round(scrollY), document.querySelectorAll('dialog[open]').length, [...document.querySelectorAll('[aria-current],.atual,[aria-expanded=true],[aria-selected=true]')].map((e) => e.id || e.dataset.painel || e.textContent.trim().slice(0, 12)).join('+'), [...document.querySelectorAll('[role=tabpanel]')].filter((e) => !e.hidden).map((e) => e.id).join('+')].join('|'));
      const modal = await p.evaluate(() => [...document.querySelectorAll('.modal')].some((m) => !m.hidden));
      await p.evaluate(() => document.querySelectorAll('dialog[open]').forEach((d) => d.close()));
      if (modal) await p.evaluate(() => { document.getElementById('btnCancelarModal')?.click(); document.querySelectorAll('.modal').forEach((m) => { m.hidden = true; }); });
      if (html === depois && chamadas.length === antes && !modal) mudos.push(`${pg}: "${info.nome}" #${info.id}`);
      if ((await p.evaluate(() => !!document.getElementById('campoPin')?.offsetParent))) { await p.goto(BASE); await p.waitForTimeout(400); await ir(p, pg); }
    }
  }
  for (const m of mudos) console.log('  sem reação:', m);
  ok(mudos.length === 0, `4: todo botão visível reage (${mudos.length} sem reação)`);
  const graves = erros.filter(grave);
  console.log([...new Set(graves.map((g) => g.replace(/http:\/\/127[^/]*\//, '')))].join('\n'));
  ok(graves.length === 0, `4: erros de script ao abrir páginas e clicar botões (${graves.slice(0, 8).join(' || ')})`);
  await ctx.close();
}

}
// ---- 6. respostas ruins da TV, página por página: vazia, null, erro 500, lenta ----
// Nenhuma aba pode quebrar (erro de script) nem ficar presa em "Carregando…"; a lenta só tem de aguentar sem quebrar.
{
  const { ctx: c0, p: p0 } = await nova();
  await p0.goto(BASE); await p0.waitForTimeout(500);
  const paginas = await p0.evaluate(() => Object.keys(PAGINAS));
  await c0.close();
  for (const resp of SO_7 ? [] : ['vazio', 'nulo', 'e500', 'lento']) {
    const problemas = [];
    for (const pg of paginas) {
      modo.resp = 'normal'; modo.pin = 'ok'; modo.sessao = true;
      const { ctx, p, erros } = await nova();
      await p.goto(BASE); await p.waitForTimeout(400);
      modo.resp = resp;
      await ir(p, pg);
      await p.waitForTimeout(resp === 'lento' ? 800 : 700);
      const presos = await p.evaluate(() => [...document.querySelectorAll('body *')].filter((e) => e.offsetParent && !e.children.length && /^Carregando(…|\.\.\.)?$/.test(e.textContent.trim())).map((e) => (e.id || e.className || e.tagName) + ''));
      const graves = erros.filter((e) => !/status of 500|Failed to load resource/.test(e));
      if (graves.length) problemas.push(`${pg}: erro de script: ${graves[0].slice(0, 110)}`);
      if (resp !== 'lento' && presos.length) problemas.push(`${pg}: preso em Carregando… (${presos.slice(0, 3).join(', ')})`);
      await ctx.close();
    }
    if (resp === 'vazio') {   // controle negativo: um "Carregando…" plantado TEM de ser achado pelo mesmo critério
      const { ctx, p } = await nova();
      await p.goto(BASE); await p.waitForTimeout(400);
      const achou = await p.evaluate(() => { const e = document.createElement('p'); e.id = 'plantado'; e.textContent = 'Carregando…'; document.body.appendChild(e);
        return [...document.querySelectorAll('body *')].filter((x) => x.offsetParent && !x.children.length && /^Carregando(…|\.\.\.)?$/.test(x.textContent.trim())).length; });
      ok(achou === 1, '6: o detector de "Carregando…" preso acha um texto plantado');
      await ctx.close();
    }
    modo.resp = 'normal';
    for (const m of problemas) console.log(`  [${resp}]`, m);
    ok(problemas.length === 0, `6: TV com resposta ${resp}: ${problemas.length} problema(s) em ${paginas.length} páginas`);
  }
}

// ---- 6b. TV que manda o cabeçalho e trava no meio do corpo (09/12/2026) ----
// O prazo do chamar() parava no cabeçalho: a barra de carregando girava para sempre. E os pedidos de fundo sem prazo
// (poderes a cada 3 s) se empilhavam, um por rodada, todos abertos.
{
  modo.resp = 'normal'; modo.pin = 'ok'; modo.sessao = true;
  const { ctx, p, erros } = await nova();
  await p.goto(BASE); await p.waitForTimeout(600);
  modo.resp = 'trava';
  const r = await p.evaluate(async () => {
    const t0 = Date.now();
    try { await chamar('GET', '/api/trava-teste'); return { ok: true, ms: Date.now() - t0 }; }
    catch (e) { return { ok: false, msg: e.message, ms: Date.now() - t0 }; }
  });
  ok(!r.ok && r.msg === 'pedido demorou demais' && r.ms < 10000, `6b: chamar() com o corpo travado desiste em ${r.ms} ms com "${r.msg}"`);
  // Poderes a cada 3 s com a TV travada: o prazo de 2,5 s fecha cada pedido antes do próximo.
  await p.evaluate(() => vigiarPoderes());
  await p.waitForTimeout(10000);
  const pendurados = abertos['/api/primeira/poderes'] || 0;
  await p.evaluate(() => pararPoderes());
  ok(pendurados <= 1, `6b: pedidos de poderes pendurados depois de 10 s com a TV travada: ${pendurados} (sem prazo: um a cada 3 s)`);
  modo.resp = 'normal';
  await p.waitForTimeout(9000);   // o que a aba pediu durante a trava também tem de desistir
  const barra = await p.evaluate(() => document.body.classList.contains('ocupado'));
  ok(!barra, '6b: a barra de carregando apaga depois que a TV trava');
  const graves = erros.filter((e) => !/Failed to load resource/.test(e));
  ok(graves.length === 0, `6b: sem erro de script com a TV travada${graves.length ? ': ' + graves[0].slice(0, 110) : ''}`);
  await ctx.close();
}

// ---- 7. o mesmo, mas DEPOIS de abrir os blocos e clicar nos botões: carregamentos que só começam num clique ou numa janela ----
// Abre todo <details>, clica em cada botão que não apaga nada (as janelas de confirmação ficam sem confirmar) e confere erro de script
// e "Carregando…" preso, nos 4 modos ruins. A lenta só vê erro de script.
{
  const { ctx: c0, p: p0 } = await nova();
  await p0.goto(BASE); await p0.waitForTimeout(500);
  const paginas = await p0.evaluate(() => Object.keys(PAGINAS));
  await c0.close();
  const PRESOS = () => [...document.querySelectorAll('body *')].filter((e) => e.offsetParent && !e.children.length && /^Carregando(…|\.\.\.)?$/.test(e.textContent.trim())).map((e) => (e.id || e.className || e.tagName) + '');
  let cliques = 0;
  varrer = async (resp, pg, plantar) => {
    const problemas = [];
    modo.resp = 'normal'; modo.pin = 'ok'; modo.sessao = true;
    const { ctx, p, erros } = await nova();
    p.on('dialog', (d) => d.dismiss().catch(() => {}));
    await p.goto(BASE); await p.waitForTimeout(400);
    await ir(p, pg);
    modo.resp = resp;
    if (plantar) await p.evaluate(() => {   // controle negativo: um carregamento de clique SEM guarda, e outro que nunca sai de "Carregando…"
      const a = document.createElement('button'); a.textContent = 'plantado-quebra';
      a.onclick = async () => { const r = await chamar('GET', '/api/fotos'); r.fotos.length; };
      const c = document.createElement('button'); c.textContent = 'plantado-preso';
      c.onclick = () => { const e = document.createElement('p'); e.textContent = 'Carregando…'; document.body.appendChild(e); };
      document.body.append(a, c);
    });
    await p.evaluate(() => document.querySelectorAll('details').forEach((d) => { d.open = true; }));
    let presosPlantados = [];
    if (plantar) { presosPlantados = await p.evaluate((f) => { document.querySelectorAll('button').forEach((b) => { if (/^plantado/.test(b.textContent)) b.click(); }); return eval(f)(); }, PRESOS.toString()); await p.waitForTimeout(300); }
    const n = plantar ? 0 : await p.evaluate(() => [...document.querySelectorAll('button')].filter((b) => b.offsetParent && !b.disabled).length);
    for (let i = 0; i < n; i++) {
      const pula = await p.evaluate((i) => {
        const b = [...document.querySelectorAll('button')].filter((x) => x.offsetParent && !x.disabled)[i];
        if (!b) return true;
        return b.type === 'submit' || /sair|desligar|reiniciar|apagar|limpar|esquecer|remover|excluir|desinstalar|confirmar|^ok$/i.test((b.getAttribute('aria-label') || '') + ' ' + b.textContent + ' ' + b.id);
      }, i);
      if (pula) continue;
      await p.evaluate((i) => [...document.querySelectorAll('button')].filter((x) => x.offsetParent && !x.disabled)[i]?.click(), i);
      cliques++;
      await p.waitForTimeout(resp === 'lento' ? 40 : 90);
      await p.evaluate(() => { document.querySelectorAll('dialog[open]').forEach((d) => d.close()); document.getElementById('btnCancelarModal')?.click(); });
      if (await p.evaluate(() => !!document.getElementById('campoPin')?.offsetParent)) { await p.goto(BASE); await p.waitForTimeout(300); await ir(p, pg); modo.resp = resp; }
    }
    await p.waitForTimeout(resp === 'lento' ? 300 : 600);
    const presos = plantar ? presosPlantados : await p.evaluate(PRESOS);
    const graves = erros.filter((e) => !/status of 500|Failed to load resource/.test(e));
    if (graves.length) problemas.push(`${pg}: erro de script depois dos cliques: ${graves[0].slice(0, 110)}`);
    if (resp !== 'lento' && presos.length) problemas.push(`${pg}: preso em Carregando… depois dos cliques (${presos.slice(0, 3).join(', ')})`);
    await ctx.close();
    modo.resp = 'normal';
    return problemas;
  };
  {
    const c = await varrer('vazio', paginas[0], true);
    ok(c.length === 2, `7: o controle negativo acha o erro de script e o "Carregando…" plantados (${c.length} de 2)`);
  }
  for (const resp of ['vazio', 'nulo', 'e500', 'lento']) {
    const problemas = [];
    for (const pg of SO_7 ? paginas.slice(0, 2) : paginas) problemas.push(...await varrer(resp, pg, false));
    for (const m of problemas) console.log(`  [7 ${resp}]`, m);
    ok(problemas.length === 0, `7: TV com resposta ${resp}, depois de clicar: ${problemas.length} problema(s), ${cliques} cliques acumulados em ${paginas.length} páginas`);
  }
}

// ---- 8. listas cheias e janelas que só abrem com um item escolhido (organizar arquivo, transmitir foto, perfis, convites...) ----
// Nas seções 6 e 7 as listas da TV de mentira vêm vazias, então o botão de cada item nunca existia. Aqui a TV manda listas cheias.
{
  const { ctx: c0, p: p0 } = await nova();
  await p0.goto(BASE); await p0.waitForTimeout(500);
  const paginas8 = await p0.evaluate(() => Object.keys(PAGINAS));
  await c0.close();
  modo.rico = true;
  // 8a: a janela "Organizar": abre com a TV boa, entra numa pasta de destino, e SÓ DEPOIS a TV passa a responder mal.
  const cenarioOrganizar = async (resp) => {
    const prob = [];
    modo.resp = 'normal'; modo.pin = 'ok'; modo.sessao = true;
    const { ctx, p, erros } = await nova();
    p.on('dialog', (d) => d.dismiss().catch(() => {}));
    await p.goto(BASE); await p.waitForTimeout(400);
    await ir(p, 'arquivos');
    await p.waitForTimeout(300);
    await p.evaluate(() => [...document.querySelectorAll('button')].find((b) => b.offsetParent && /^Organi[sz]/i.test(b.textContent.trim()))?.click());
    await p.waitForTimeout(250);
    if (!await p.evaluate(() => document.getElementById('organizar')?.open === true)) prob.push('arquivos: a janela Organizar não abriu (a lista de teste não mostrou itens?)');
    await p.evaluate(() => [...document.querySelectorAll('#pastasDestino button')][0]?.click());   // entra em Fotos, com a TV boa
    await p.waitForTimeout(250);
    modo.resp = resp;
    for (const id of ['subirDestino', 'salvarOrganizar']) {
      await p.evaluate((i) => { const b = document.getElementById(i); if (b && !b.disabled) b.click(); }, id);
      await p.waitForTimeout(resp === 'lento' ? 60 : 300);
    }
    await p.evaluate(() => [...document.querySelectorAll('#pastasDestino button')][0]?.click());
    await p.waitForTimeout(resp === 'lento' ? 60 : 400);
    const presos = await p.evaluate(() => [...document.querySelectorAll('#organizar *')].filter((e) => e.offsetParent && !e.children.length && /^Carregando(…|\.\.\.)?$/.test(e.textContent.trim())).length);
    const graves = erros.filter((e) => !/status of 500|Failed to load resource/.test(e));
    if (graves.length) prob.push(`Organizar: erro de script: ${graves[0].slice(0, 110)}`);
    if (resp !== 'lento' && presos) prob.push('Organizar: a lista de pastas ficou em "Carregando…"');
    await ctx.close(); modo.resp = 'normal';
    return prob;
  };
  for (const resp of ['vazio', 'nulo', 'e500', 'lento']) {
    const pr = await cenarioOrganizar(resp);
    for (const m of pr) console.log(`  [8a ${resp}]`, m);
    ok(pr.length === 0, `8a: janela Organizar com a TV respondendo ${resp}: ${pr.length} problema(s)`);
  }
  // 8b: todas as páginas, com listas cheias, nos 4 modos ruins (o mesmo varredor da seção 7).
  for (const resp of ['vazio', 'nulo', 'e500', 'lento']) {
    const pr = [];
    for (const pg of SO_7 ? paginas8.slice(0, 3) : paginas8) pr.push(...await varrer(resp, pg, false));
    for (const m of pr) console.log(`  [8b ${resp}]`, m);
    ok(pr.length === 0, `8b: listas cheias, TV com resposta ${resp}, depois de clicar: ${pr.length} problema(s)`);
  }
  modo.rico = false;
}

// ---- 9. nome de cada botão para o leitor de tela: dois botões com o MESMO nome, na mesma página, não se distinguem ("Organizar, Organizar, Organizar") ----
{
  modo.rico = true; modo.resp = 'normal'; modo.pin = 'ok'; modo.sessao = true;
  const { ctx, p } = await nova();
  await p.goto(BASE); await p.waitForTimeout(500);
  const paginas9 = await p.evaluate(() => Object.keys(PAGINAS));
  const repetidos = [], avisos = [];
  for (const pg of paginas9) {
    await ir(p, pg);
    await p.evaluate(() => document.querySelectorAll('details').forEach((d) => { d.open = true; }));
    await p.waitForTimeout(200);
    const r = await p.evaluate(() => {
      // Ordem da especificação: aria-labelledby (cada id: o aria-label dele, se tiver, senão o texto) > aria-label > texto > title.
      const nome = (e) => {
        const ids = (e.getAttribute('aria-labelledby') || '').split(/\s+/).filter(Boolean);
        const viaIds = ids.map((i) => { const x = document.getElementById(i); return x ? (x === e ? (x.getAttribute('aria-label') || x.textContent) : x.textContent) : ''; }).join(' ');
        return (viaIds || e.getAttribute('aria-label') || e.textContent || e.title || '').trim().replace(/\s+/g, ' ');
      };
      const cont = {};
      for (const e of document.querySelectorAll('button, a[href], [role=button]')) { if (!e.offsetParent) continue; const n = nome(e); if (n) (cont[n] ||= []).push(e.id || e.className || e.tagName); if (/^(cast|delete|Copiar)$/.test(n)) (window.__amostra ||= []).push(e.outerHTML.slice(0, 160)); }
      return { rep: Object.entries(cont).filter(([, v]) => v.length > 1).map(([n, v]) => `${n} ×${v.length}`), amostra: window.__amostra || [] };
    });
    for (const x of r.amostra.slice(0, 3)) console.log('  [9a]', pg, x);
    for (const x of r.rep) (/^(Organi[sz]e|Download|Show on TV|Pin to Home|Remove from Home|cast|delete|Copy)\s*×/i.test(x) ? repetidos : avisos).push(`${pg}: ${x}`);
  }
  for (const m of avisos) console.log('  [9] (aviso, rótulo repetido sob títulos de blocos diferentes)', m);
  for (const m of repetidos) console.log('  [9]', m);
  await ctx.close(); modo.rico = false;
  ok(repetidos.length === 0, `9: botões com o mesmo nome na mesma página: ${repetidos.length}`);
}

// ---- 10. câmera aberta não fica ligada quando o painel some (outro app por cima, tela apagada) ----
{
  modo.rico = false; modo.resp = 'normal'; modo.pin = 'ok'; modo.sessao = true;
  const { ctx, p } = await nova();
  // Câmera de mentira: um canvas filmado. Guarda cada trilha para saber se foi parada.
  await p.addInitScript(() => {
    window.__trilhas = [];
    const falso = async () => {
      const c = document.createElement('canvas'); c.width = 64; c.height = 48; c.getContext('2d').fillRect(0, 0, 64, 48);
      const f = c.captureStream(5); window.__trilhas.push(...f.getTracks()); return f;
    };
    Object.defineProperty(navigator, 'mediaDevices', { value: { getUserMedia: falso, enumerateDevices: async () => [] } });
  });
  await p.goto(BASE); await p.waitForTimeout(500);
  for (const [nomeCamera, botao] of [['QR de restaurar', 'btnLerRecuperacao'], ['QR de mudar de TV', 'btnLerMudarTv'], ['calibração', 'btnCalibrarImagem']]) {
    await p.evaluate((id) => { window.__trilhas.length = 0; document.getElementById(id).click(); }, botao);
    await p.waitForTimeout(800);
    const antes = await p.evaluate(() => window.__trilhas.map((t) => t.readyState));
    await p.evaluate(() => { Object.defineProperty(document, 'hidden', { configurable: true, get: () => true }); document.dispatchEvent(new Event('visibilitychange')); });
    await p.waitForTimeout(300);
    const depois = await p.evaluate(() => window.__trilhas.map((t) => t.readyState));
    await p.evaluate(() => { delete document.hidden; });
    ok(antes.join() === 'live' && depois.join() === 'ended', `10: câmera da ${nomeCamera} para quando o painel some (antes: ${antes}; depois: ${depois})`);
    await p.waitForTimeout(2500);
  }
  await ctx.close();
}

await navegador.close();
servidor.close();
console.log(falhas.length ? `\n${falhas.length} falha(s)` : '\ntudo certo');
process.exit(falhas.length ? 1 : 0);
