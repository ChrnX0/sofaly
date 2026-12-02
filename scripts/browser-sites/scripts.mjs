// Lê do código Kotlin os dois scripts que o navegador injeta nas páginas (BrowserReader.SCRIPT e BrowserCleaner.SCRIPT),
// para o teste rodar EXATAMENTE o que vai para a TV, sem uma cópia que fique velha.
import { readFileSync } from 'node:fs'

const WEB = 'core/src/main/kotlin/br/paulo/tvlauncher/web/'

function unescapeKotlin(s) {
  return s.replace(/\\(["'\\nt$])/g, (_, c) => ({ n: '\n', t: '\t' }[c] ?? c))
}

/** O texto de `val SCRIPT: String = ( "..." + "..." + BrowserReader.ID + ... )` de um arquivo Kotlin. */
export function kotlinScript(file, ids = {}) {
  const src = readFileSync(WEB + file, 'utf8')
  const ini = src.indexOf('val SCRIPT: String = (')
  if (ini < 0) throw new Error(`${file}: não achei "val SCRIPT: String = ("`)
  let fim = src.indexOf('\n        )', ini)
  if (fim < 0) throw new Error(`${file}: não achei o fim do SCRIPT`)
  const corpo = src.slice(ini + 'val SCRIPT: String = ('.length, fim)
  let out = ''
  for (const m of corpo.matchAll(/"((?:[^"\\]|\\.)*)"|(BrowserReader\.ID|\bID\b)/g)) {
    out += m[1] !== undefined ? unescapeKotlin(m[1]) : ids.ID
  }
  if (!out.startsWith('(function(){')) throw new Error(`${file}: script lido não parece um script (${out.slice(0, 40)})`)
  return out
}

export function loadScripts() {
  const idLine = readFileSync(WEB + 'BrowserReader.kt', 'utf8').match(/const val ID = "([^"]+)"/)
  if (!idLine) throw new Error('BrowserReader.ID não encontrado')
  const ID = idLine[1]
  return { ID, reader: kotlinScript('BrowserReader.kt', { ID }), cleaner: kotlinScript('BrowserCleaner.kt', { ID }) }
}
