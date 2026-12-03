#!/usr/bin/env node
// Play Store graphics and the app's own icon/banner, all from the SAME Sofaly drawing (render-brand-icons.js ->
// SofalyLogo.drawSymbol). Why (03/12/2026): the launcher and the phone app still shipped the old "One TV" icon (teal ring
// with play) and the TV banner said "One TV", so the TV's app list showed the old name; the Play listing needs the
// icon (512), the Android TV banner (1280 x 720) and a feature graphic (1024 x 500) that match what the TV shows.
//
// Sizes (Play Console Help, "Add preview assets", read 03/12/2026): icon 512 x 512 32-bit PNG up to 1024 KB;
// TV banner 1280 x 720 JPEG or 24-bit PNG without alpha; feature graphic 1024 x 500 JPEG or 24-bit PNG without alpha.
//
// Writes:
//   app + celular  res/drawable/ic_onetv_frente.xml   adaptive icon foreground (symbol in the 66 dp safe zone of 108 dp)
//   app + celular  res/values*/  onetv_icone_fundo     the graphite tile #141413 (was #121212)
//   app            res/drawable-xhdpi/banner_onetv.png 640 x 360 (320 x 180 dp), symbol + "Sofa"/"ly"
//   <out>/icone-512.png, <out>/banner-tv-1280x720.png  (out = argv[2], default build/play-loja)
// The feature graphic is composed from a real screen render: scripts/render-play-feature.js.
// Usage: node scripts/render-play-assets.js [/mnt/project-files/play-loja]
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');
const { simbolo, svg, CAIXA, TILE, ORANGE } = require('./render-brand-icons.js');

const ROOT = path.join(__dirname, '..');
const OUT = process.argv[2] || path.join(ROOT, 'build/play-loja');

/** Rounded rectangle as path data (vector drawables have no <rect>). */
function rr(x, y, w, h, r) {
  return `M${x + r},${y} H${x + w - r} A${r},${r} 0 0 1 ${x + w},${y + r} V${y + h - r} A${r},${r} 0 0 1 ${x + w - r},${y + h} ` +
    `H${x + r} A${r},${r} 0 0 1 ${x},${y + h - r} V${y + r} A${r},${r} 0 0 1 ${x + r},${y} Z`;
}

/** The symbol as an Android vector, centred inside the 66 dp safe circle of the 108 dp adaptive icon. */
function vetor() {
  // 56 of 108: the arms' corners stay inside the round mask (66 dp safe circle); 64 poked out at the bottom corners.
  const s = 56 / Math.max(CAIXA.w, CAIXA.h);
  const cx = CAIXA.x + CAIXA.w / 2, cy = CAIXA.y + CAIXA.h / 2;
  const tx = (54 - cx * s).toFixed(3), ty = (54 - cy * s).toFixed(3);
  const p = (d, extra) => `        <path android:pathData="${d}" ${extra} />`;
  const fill = `android:fillColor="${ORANGE}"`;
  return `<?xml version="1.0" encoding="utf-8"?>
<!-- Sofaly icon (03/12/2026): the sofa-TV of SofalyLogo.drawSymbol, written by scripts/render-play-assets.js (do not edit by
     hand; change the drawing there and in SofalyLogo.kt together). Replaces the old "One TV" ring. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <group android:scaleX="${s.toFixed(4)}" android:scaleY="${s.toFixed(4)}" android:translateX="${tx}" android:translateY="${ty}">
${p('M60,36 L35,18 M60,36 L89,24', `android:strokeColor="${ORANGE}" android:strokeWidth="8.5" android:strokeLineCap="round" android:fillColor="#00000000"`)}
${p('M51,38 A9,9 0 0 1 69,38 Z', fill)}
${p(rr(23.75, 35.25, 72.5, 57.5, 15.75), `android:fillColor="#1E1E1E" android:strokeColor="${ORANGE}" android:strokeWidth="13.5"`)}
${p(rr(3.5, 59, 20.5, 40.5, 9.5), fill)}
${p(rr(96, 59, 20.5, 40.5, 9.5), fill)}
${p(rr(12, 86, 96, 13.5, 5), fill)}
${p('M12.5,92 L24.5,92 L17,108.8 Q16,111 13.6,111 L11.4,111 Q9,111 9.3,108.6 Z M107.5,92 L95.5,92 L103,108.8 Q104,111 106.4,111 L108.6,111 Q111,111 110.7,108.6 Z', fill)}
${p('M37,65 Q37,54 48,53', 'android:strokeColor="#FFF3E6" android:strokeAlpha="0.85" android:strokeWidth="5.5" android:strokeLineCap="round" android:fillColor="#00000000"')}
    </group>
</vector>
`;
}

/** Symbol beside "Sofa" + "ly" (Nunito 700), like og.png, on the site's graphite. */
function marcaHtml(w, h, letra, gap) {
  const fonte = fs.readFileSync(path.join(ROOT, 'app/src/main/assets/painel/nunito.woff2')).toString('base64');
  const alt = letra * 1.07;
  const marca = `<svg width="${alt * CAIXA.w / CAIXA.h}" height="${alt}" viewBox="${CAIXA.x} ${CAIXA.y} ${CAIXA.w} ${CAIXA.h}">${simbolo(true)}</svg>`;
  return `<html><head><style>
    @font-face { font-family: N; src: url(data:font/woff2;base64,${fonte}); font-weight: 200 1000; }
    body { margin: 0; width: ${w}px; height: ${h}px; display: flex; align-items: center; justify-content: center; gap: ${gap}px;
      background: radial-gradient(ellipse 70% 80% at 30% 20%, #262626 0%, #161616 55%, #121212 100%); }
    .w { font: 700 ${letra}px/1 N; letter-spacing: -.02em; color: #FFFFFF; margin-top: ${letra * 0.08}px; }
    .w b { color: ${ORANGE}; font-weight: 700; }
  </style></head><body>${marca}<span class="w">Sofa<b>ly</b></span></body></html>`;
}

(async () => {
  fs.mkdirSync(OUT, { recursive: true });
  for (const mod of ['app', 'celular']) {
    fs.writeFileSync(path.join(ROOT, mod, 'src/main/res/drawable/ic_onetv_frente.xml'), vetor());
  }
  const browser = await chromium.launch();
  const page = await browser.newPage();
  // Play icon: full-bleed square (Play rounds it itself), symbol inside the safe area, opaque.
  await page.setViewportSize({ width: 512, height: 512 });
  await page.setContent(`<html><body style="margin:0">${svg(512, 0.66, 'square')}</body></html>`);
  // omitBackground keeps the alpha channel: Play asks for a 32-bit PNG (the tile itself is opaque).
  await page.locator('svg').screenshot({ path: path.join(OUT, 'icone-512.png'), omitBackground: true });
  // Chromium drops the alpha channel of an opaque picture; Play wants 32-bit, so rewrite it as RGBA (Pillow).
  try {
    require('child_process').execFileSync('python3', ['-c',
      'import sys; from PIL import Image; Image.open(sys.argv[1]).convert("RGBA").save(sys.argv[1])', path.join(OUT, 'icone-512.png')]);
  } catch (e) { console.warn('icone-512.png is 24-bit: convert it to RGBA (32-bit) before uploading', e.message); }
  // TV banner: Play listing (1280 x 720) and the app's own banner (640 x 360 at xhdpi = 320 x 180 dp).
  for (const [arq, w, h] of [[path.join(OUT, 'banner-tv-1280x720.png'), 1280, 720],
                             [path.join(ROOT, 'app/src/main/res/drawable-xhdpi/banner_onetv.png'), 640, 360]]) {
    await page.setViewportSize({ width: w, height: h });
    await page.setContent(marcaHtml(w, h, Math.round(h * 0.30), Math.round(h * 0.06)));
    await page.evaluate(() => document.fonts.ready);
    await page.screenshot({ path: arq, omitBackground: false });
    console.log(arq, `${w}x${h}`);
  }
  await browser.close();
})();
