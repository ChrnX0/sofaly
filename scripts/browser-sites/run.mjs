// Teste do navegador do Sofaly que roda SEM a TV (item 5 da fila do navegador, 02/12/2026).
//
// Porquê: a lista fixa de 10 sites (estudo do navegador, seção 8) só rodava na Sala, à mão, por uma pessoa; e os
// scripts "Modo leitura" e "Limpar página" só tinham teste de texto, nunca foram executados numa página de verdade.
// Para quê: a cada versão e a cada mudança nesses scripts, o que dá para provar sem TV é provado sozinho.
// Como: um Chromium sem tela executa os MESMOS scripts que o Kotlin injeta (lidos de BrowserReader.kt/BrowserCleaner.kt).
//   node scripts/browser-sites/run.mjs fixtures   páginas locais com resultado conhecido; QUEBRA o job se o script errar
//   node scripts/browser-sites/run.mjs sites      os sites reais da lista; só RELATA (site muda, rede cai): nunca quebra
// Limites (ficam no relatório): Chromium não é o WebView do Android, não faz DRM e não mede memória nem cursor de TV.
import { createRequire } from 'node:module'
const { chromium } = createRequire(import.meta.url)('playwright')
import { createServer } from 'node:http'
import { readFileSync, appendFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { loadScripts } from './scripts.mjs'

const modo = process.argv[2]
const { ID, reader, cleaner } = loadScripts()
const TV_UA = readFileSync('core/src/main/kotlin/br/paulo/tvlauncher/web/BrowserRules.kt', 'utf8').match(/TV_USER_AGENT = "([^"]+)"/)?.[1]
const VIDEO = /\.(m3u8|mpd|mp4|m4v|webm)(\?|#|$)/i   // as mesmas extensões de VideoSniffer.kindOf

function resumo(linhas) {
  const txt = linhas.join('\n') + '\n'
  console.log(txt)
  if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, txt)
}

async function fixtures() {
  const servidor = createServer((req, res) => {
    try {
      const f = decodeURIComponent(req.url.slice(1).split('?')[0])
      res.writeHead(200, { 'content-type': 'text/html; charset=utf-8' })
      res.end(readFileSync(`scripts/browser-sites/fixtures/${f}`))
    } catch { res.writeHead(404); res.end() }
  }).listen(0)
  const base = `http://127.0.0.1:${servidor.address().port}/`
  const browser = await chromium.launch({ args: ['--no-sandbox'] })
  const falhas = []
  const confere = (cond, msg) => { if (!cond) falhas.push(msg) }
  const abrir = async (f) => { const p = await browser.newPage({ viewport: { width: 960, height: 540 } }); await p.goto(base + f); return p }
  try {
    // Limpar página: o banner (fixo, 45% da tela) some; a barra pequena e o botão de chat ficam; a rolagem volta.
    let p = await abrir('cookie.html')
    const n = await p.evaluate(cleaner)
    confere(Number(n) === 2, `limpar: esperava 2 elementos escondidos (faixa grande + aviso de cookie), veio ${n}`)
    confere(await p.$eval('#faixa', e => getComputedStyle(e).display) === 'none', 'limpar: a camada grande (>=25% da tela) não foi escondida')
    confere(await p.$eval('#cookie-banner', e => getComputedStyle(e).display) === 'none', 'limpar: o aviso de cookie pequeno não foi escondido pelo nome')
    confere(await p.$eval('#nav', e => getComputedStyle(e).display) !== 'none', 'limpar: escondeu a barra pequena do site')
    confere(await p.$eval('#chat', e => getComputedStyle(e).display) !== 'none', 'limpar: escondeu o botão de chat pequeno')
    confere(await p.evaluate(() => getComputedStyle(document.body).overflow) === 'auto', 'limpar: não devolveu a rolagem da página')
    confere(await p.$('#faixa') !== null, 'limpar: apagou a camada em vez de só esconder')
    await p.close()

    p = await abrir('limpa.html')
    confere(await p.evaluate(cleaner) === '0', 'limpar: página limpa deveria devolver "0"')
    await p.close()

    // Modo leitura: liga ('on'), mostra só o texto (lista de dentro sem repetir a de fora, texto de HTML como texto), desliga ('off').
    p = await abrir('artigo.html')
    confere(await p.evaluate(reader) === 'on', 'leitura: esperava "on" no artigo')
    const textos = await p.$$eval(`#${ID} > *:not(img)`, els => els.map(e => e.textContent))
    confere(textos.length === 8, `leitura: esperava 8 blocos de texto (título da página, h1, p, h2, 3 li folha... ), vieram ${textos.length}: ${JSON.stringify(textos.map(t => t.slice(0, 20)))}`)
    confere(textos[0] === 'Artigo', 'leitura: o título da página devia ser o primeiro bloco')
    confere(await p.$$eval(`#${ID} > img`, els => els.length) === 1, 'leitura: esperava só a imagem grande (a de 16 px é rastreador e fica de fora)')
    confere(!textos.some(t => t.includes('Amazonas') && t.includes('Sul do país')), 'leitura: o item de fora repetiu o texto dos de dentro')
    confere(textos.some(t => t.startsWith('<img src=x')), 'leitura: o texto com "<img" tem de aparecer como texto')
    confere(await p.evaluate(() => window.__xss) === undefined, 'leitura: HTML da página virou código (XSS)')
    confere(!textos.some(t => t === 'curto' || t === 'Início'), 'leitura: pegou texto curto de rodapé/menu')
    confere(await p.evaluate(reader) === 'off', 'leitura: segunda chamada devia desligar ("off")')
    confere(await p.$(`#${ID}`) === null, 'leitura: a camada continuou depois de desligar')
    await p.close()

    p = await abrir('vazia.html')
    confere(await p.evaluate(reader) === 'empty', 'leitura: página sem texto devia dar "empty"')
    await p.close()
  } finally { await browser.close(); servidor.close() }
  resumo(['## Navegador: scripts em páginas de teste', '',
    falhas.length ? falhas.map(f => `- ❌ ${f}`).join('\n') : '- ✅ Limpar página e Modo leitura se comportam como o contrato (5 páginas de teste)'])
  if (falhas.length) process.exit(1)
}

async function sites() {
  const lista = JSON.parse(readFileSync('scripts/browser-sites/sites.json', 'utf8')).sites
  const browser = await chromium.launch({ args: ['--no-sandbox'] })
  const linhas = []
  for (const s of lista) {
    const t0 = Date.now()
    const r = { n: s.n, nome: s.nome, url: s.url }
    try {
      const ctx = await browser.newContext({ viewport: { width: 960, height: 540 }, ...(s.tv && TV_UA ? { userAgent: TV_UA } : {}) })
      const p = await ctx.newPage()
      const videos = new Set()
      p.on('request', q => { if (VIDEO.test(q.url())) videos.add(q.url()) })
      const resp = await p.goto(s.url, { timeout: 45000, waitUntil: 'domcontentloaded' })
      await p.waitForTimeout(4000)
      r.status = resp?.status()
      r.titulo = (await p.title()).slice(0, 60)
      r.carregouEm = Date.now() - t0
      r.limpar = await p.evaluate(cleaner)
      r.leitura = await p.evaluate(reader)
      if (r.leitura === 'on') await p.evaluate(reader)   // desliga de novo
      r.videos = videos.size
      await ctx.close()
    } catch (e) { r.erro = String(e.message ?? e).split('\n')[0].slice(0, 120) }
    linhas.push(r)
  }
  await browser.close()
  mkdirSync('browser-sites-out', { recursive: true })
  writeFileSync('browser-sites-out/sites.json', JSON.stringify(linhas, null, 1))
  const cel = r => r.erro ? `❌ ${r.erro}` : `HTTP ${r.status}`
  resumo(['## Navegador: lista fixa de sites (sem TV; só relata, não reprova)', '',
    '| # | Site | Abriu | Título | Limpar (escondidos) | Modo leitura | Vídeos vistos | ms |', '|---|---|---|---|---|---|---|---|',
    ...linhas.map(r => `| ${r.n} | ${r.nome} | ${cel(r)} | ${r.titulo ?? ''} | ${r.limpar ?? ''} | ${r.leitura ?? ''} | ${r.videos ?? ''} | ${r.carregouEm ?? ''} |`),
    '', 'Limites: Chromium não é o WebView da TV; sem DRM (Netflix, login do Globoplay), sem memória (PSS) e sem cursor. Isso continua na Sala.'])
}

if (modo === 'fixtures') await fixtures()
else if (modo === 'sites') await sites()
else { console.error('uso: node scripts/browser-sites/run.mjs fixtures|sites'); process.exit(2) }
