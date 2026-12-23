// O painel e as páginas que a TV serve têm de rodar no navegador mais velho que o app do celular aceita:
// Chrome/WebView 74 (Android 10 de fábrica) e Safari 15.4. Recusa sintaxe mais nova que ES2019, chamadas a API mais nova
// que não tenha complemento em painel/compat.js, e `inset` no CSS (Chrome 87). Uso: node scripts/panel-old-browsers.mjs
// (precisa de `acorn` e `acorn-walk` no node_modules).
import fs from 'node:fs';
import * as acorn from 'acorn';
import * as walk from 'acorn-walk';

const raiz = 'app/src/main/assets/';
const falhas = [];
// Método -> primeira versão do Chrome que tem. Precisa de um deles? Complete em compat.js e tire daqui.
const NOVAS = {
  at: 92, replaceAll: 85, findLast: 97, findLastIndex: 97, toSorted: 110, toReversed: 110, toSpliced: 110, hasOwn: 93,
  allSettled: 76, any: 85, groupBy: 117, withResolvers: 119, randomUUID: 92, structuredClone: 98, checkVisibility: 105,
  showPicker: 99, reportError: 95,
};
// Estes compat.js completa, mas só o painel o carrega: nas páginas familia/ e fone/ continuam proibidos.
const SO_NO_PAINEL = { replaceChildren: 86 };
const CLASSES = { WeakRef: 84, FinalizationRegistry: 84, CompressionStream: 80, DecompressionStream: 80 };

function conferirJs(nome, codigo) {
  let arvore;
  try {
    arvore = acorn.parse(codigo, { ecmaVersion: 2019, locations: true });
  } catch (e) {
    falhas.push(`${nome}: sintaxe mais nova que ES2019 (?. ?? ||= campos de classe...): ${e.message}`);
    return;
  }
  walk.full(arvore, (n) => {
    const onde = () => `${nome}:${n.loc.start.line}`;
    if (n.type === 'CallExpression') {
      const c = n.callee;
      const chamada = c.type === 'Identifier' ? c.name : c.type === 'MemberExpression' && !c.computed ? c.property.name : '';
      if (!nome.startsWith('painel/') && Object.prototype.hasOwnProperty.call(SO_NO_PAINEL, chamada)) {
        falhas.push(`${onde()}: ${chamada}() pede Chrome ${SO_NO_PAINEL[chamada]} e esta página não carrega compat.js`);
      }
      if (Object.prototype.hasOwnProperty.call(NOVAS, chamada)) falhas.push(`${onde()}: ${chamada}() pede Chrome ${NOVAS[chamada]}`);
    }
    if (n.type === 'NewExpression' && Object.prototype.hasOwnProperty.call(CLASSES, n.callee.name)) {
      falhas.push(`${onde()}: ${n.callee.name} pede Chrome ${CLASSES[n.callee.name]}`);
    }
  });
}

let paginas = 0;
for (const pasta of ['painel', 'familia', 'fone']) {
  for (const arquivo of fs.readdirSync(raiz + pasta)) {
    const nome = `${pasta}/${arquivo}`;
    const ler = () => fs.readFileSync(raiz + nome, 'utf8');
    if (arquivo.endsWith('.js')) { paginas++; conferirJs(nome, ler()); }
    if (arquivo.endsWith('.html')) {
      paginas++;
      let i = 0;
      for (const m of ler().matchAll(/<script(?![^>]*\bsrc=)[^>]*>([\s\S]*?)<\/script>/g)) conferirJs(`${nome} <script ${++i}>`, m[1]);
    }
    if (arquivo.endsWith('.css') || arquivo.endsWith('.html')) {
      ler().split('\n').forEach((linha, i) => {
        if (/(^|[{;"'])\s*inset(-inline|-block)?\s*:/.test(linha)) falhas.push(`${nome}:${i + 1}: inset pede Chrome 87; use top/right/bottom/left`);
      });
    }
  }
}

// O complemento tem de ser o primeiro script do painel: o que vem depois já conta com ele.
const primeiro = /<script\b[^>]*\bsrc="([^"]+)"/.exec(fs.readFileSync(raiz + 'painel/index.html', 'utf8'));
if (!primeiro || primeiro[1] !== 'compat.js') falhas.push('painel/index.html: compat.js tem de ser o primeiro script');

if (falhas.length) {
  console.error(falhas.join('\n'));
  console.error(`\n${falhas.length} falha(s): o painel não roda no navegador mais velho que o app aceita.`);
  process.exit(1);
}
console.log(`ok: ${paginas} arquivos rodam em Chrome/WebView 74.`);
