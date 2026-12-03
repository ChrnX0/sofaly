// Roda a linhaChave do extras.js (uma chave de Extras no painel) com um DOM de mentira e diz o que a linha mostra.
// Uso: node switch-row.js <extras.js> <estado.json> <chave>
// Saída: JSON { nome: "texto do nome", dicas: ["texto de cada dica embaixo do nome"] }
'use strict';
const vm = require('vm'), fs = require('fs');
const [arquivo, estadoArq, chave] = process.argv.slice(2);
const fonte = fs.readFileSync(arquivo, 'utf8');
const ini = fonte.indexOf('function linhaChave(');
// Fim = a próxima função de nível de cima (o nome da seguinte já mudou: carregarChaves -> carregarChavesExtras).
const prox = ini < 0 ? null : /\n(?:async )?function /.exec(fonte.slice(ini + 1));
const fim = prox ? ini + 1 + prox.index : -1;
if (ini < 0 || fim < ini) throw new Error('linhaChave não encontrada');
const iniNomes = fonte.indexOf('const NOMES_CHAVES');
const fimNomes = fonte.indexOf('\n};', iniNomes);
if (iniNomes < 0 || fimNomes < iniNomes) throw new Error('NOMES_CHAVES não encontrado');
const trecho = fonte.slice(iniNomes, fimNomes + 3) + '\n' +
  fonte.slice(ini, fim).replace(/\/\*\*[\s\S]*$/, '');   // tira o comentário da função seguinte

function elemento(tag) {
  const classes = new Set();
  return {
    tagName: tag.toUpperCase(), dataset: {}, filhos: [], atributos: {}, ouvintes: {}, texto: '',
    get className() { return [...classes].join(' '); },
    set className(v) { classes.clear(); String(v).split(/\s+/).filter(Boolean).forEach((c) => classes.add(c)); },
    classList: { toggle: (c, on) => { if (on) classes.add(c); else classes.delete(c); }, add: (c) => classes.add(c), contains: (c) => classes.has(c) },
    get textContent() { return this.texto + this.filhos.map((f) => f.textContent).join(''); },
    set textContent(v) { this.texto = String(v); this.filhos = []; },
    setAttribute(n, v) { this.atributos[n] = v; },
    addEventListener(t, f) { this.ouvintes[t] = f; },
    append(...f) { this.filhos.push(...f); },
    closest: () => null,
  };
}
const ctx = { document: { createElement: elemento }, console };
vm.createContext(ctx);
vm.runInContext(trecho + '\nthis.linhaChave = linhaChave;', ctx);
const e = JSON.parse(fs.readFileSync(estadoArq, 'utf8'));
const linha = ctx.linhaChave(chave, !!e.chaves[chave], e);
const nome = linha.filhos.find((f) => f.className.includes('nome-chave'));
const dicas = [];
const andar = (n) => { for (const f of n.filhos) { if (f.className.includes('dica-chave')) dicas.push(f.textContent); andar(f); } };
andar(linha);
process.stdout.write(JSON.stringify({ nome: nome ? nome.texto : null, dicas }));
