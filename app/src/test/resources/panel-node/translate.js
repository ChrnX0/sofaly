// Roda o i18n.js de verdade (com o arquivo de uma língua) sem navegador e traduz textos soltos.
// Uso: node translate.js <pasta do painel> <língua> <arquivo JSON com a lista de textos>
// Saída: JSON com a tradução de cada texto (null = ficou em português).
'use strict';
const vm = require('vm'), fs = require('fs'), path = require('path');
const [pasta, lingua, entrada] = process.argv.slice(2);
const ctx = {
  navigator: { languages: [lingua] },
  document: { documentElement: {}, title: '', write() {} },
  MutationObserver: class { observe() {} },
};
ctx.window = ctx;
vm.createContext(ctx);
vm.runInContext(fs.readFileSync(path.join(pasta, 'i18n.js'), 'utf8'), ctx);
vm.runInContext(fs.readFileSync(path.join(pasta, `i18n-${lingua}.js`), 'utf8'), ctx);
const textos = JSON.parse(fs.readFileSync(entrada, 'utf8'));
process.stdout.write(JSON.stringify(textos.map((t) => ctx.traduzirPainel(t))));
