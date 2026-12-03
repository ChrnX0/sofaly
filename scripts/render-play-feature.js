#!/usr/bin/env node
// Play Store feature graphic (1024 x 500, 24-bit, no alpha), one per language: the slogan on the left and a REAL screen
// of the app on the right (a PNG from the screen test, app/build/telas/..., 1920 x 1080). Play's guidance (read
// 03/12/2026): show the experience, not a big copy of the icon, so the brand is only the small wordmark.
// Usage: node scripts/render-play-feature.js <out.png> <lang en|pt> <screen.png>
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');
const { ORANGE } = require('./render-brand-icons.js');

const ROOT = path.join(__dirname, '..');
const [out, lang, tela] = process.argv.slice(2);
// Slogan decided by Paulo on 27/11/2026 (docs/play/loja.md).
const SLOGAN = { en: 'Cozy time<br>on your TV.', pt: 'Aconchego<br>na sua TV.' }[lang];
if (!out || !SLOGAN || !tela) { console.error('usage: render-play-feature.js <out.png> <en|pt> <screen.png>'); process.exit(2); }

(async () => {
  const fonte = fs.readFileSync(path.join(ROOT, 'app/src/main/assets/painel/nunito.woff2')).toString('base64');
  const img = fs.readFileSync(tela).toString('base64');
  const browser = await chromium.launch();
  const page = await browser.newPage();
  await page.setViewportSize({ width: 1024, height: 500 });
  await page.setContent(`<html><head><style>
    @font-face { font-family: N; src: url(data:font/woff2;base64,${fonte}); font-weight: 200 1000; }
    body { margin: 0; width: 1024px; height: 500px; overflow: hidden; position: relative;
      background: radial-gradient(ellipse 70% 90% at 20% 30%, #262626 0%, #161616 55%, #121212 100%); }
    .marca { position: absolute; left: 56px; top: 52px; font: 700 30px/1 N; color: #fff; letter-spacing: -.02em; }
    .marca b { color: ${ORANGE}; font-weight: 700; }
    .slogan { position: absolute; left: 56px; top: 150px; font: 800 64px/1.08 N; color: #fff; letter-spacing: -.02em; }
    .tela { position: absolute; left: 470px; top: 70px; width: 640px; height: 360px; border-radius: 18px; overflow: hidden;
      box-shadow: 0 24px 60px rgba(0,0,0,.55), 0 0 0 1px rgba(255,255,255,.10); }
    .tela img { width: 100%; height: 100%; display: block; }
  </style></head><body>
    <div class="marca">Sofa<b>ly</b></div>
    <div class="slogan">${SLOGAN}</div>
    <div class="tela"><img src="data:image/png;base64,${img}"></div>
  </body></html>`);
  await page.evaluate(() => document.fonts.ready);
  await page.screenshot({ path: out, type: out.endsWith('.jpg') ? 'jpeg' : 'png', ...(out.endsWith('.jpg') ? { quality: 92 } : {}) });
  await browser.close();
  console.log(out, '1024x500');
})();
