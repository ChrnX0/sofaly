package br.paulo.tvlauncher

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Os scripts do painel são clássicos (sem type="module"): todos dividem o mesmo escopo global. Dois arquivos com a
 * mesma função no nível de cima = vale a do último <script>, sem erro nenhum. Foi assim em 03/12/2026: extras.js e
 * chave.js tinham `carregarChaves`; a da digital (chave.js, carregada depois) tomou o lugar, as chaves de Extras
 * sumiram e "Salvar" do filtro noturno gravava 00:00-00:00. Com const/let repetido é pior: o segundo arquivo inteiro
 * deixa de rodar (SyntaxError). Este teste lê os <script src> do index.html e recusa nome repetido entre arquivos.
 */
class PanelScriptNamesTest {
    private fun folder(): File = listOf("src/main/assets/painel", "app/src/main/assets/painel").map(::File).first { it.isDirectory }

    /** Os <script src="..."> clássicos do index.html, na ordem em que o navegador roda. */
    private fun classicScripts(): List<String> {
        val html = File(folder(), "index.html").readText()
        return Regex("""<script\b([^>]*)>""", RegexOption.IGNORE_CASE).findAll(html).mapNotNull { m ->
            val attrs = m.groupValues[1]
            if (Regex("""type\s*=\s*["']module["']""").containsMatchIn(attrs)) null
            else Regex("""\bsrc\s*=\s*["']([^"']+)["']""").find(attrs)?.groupValues?.get(1)
        }.toList()
    }

    @Test fun noTopLevelNameIsDeclaredInTwoScripts() {
        val scripts = classicScripts()
        assertTrue("o index.html tem os scripts do painel", scripts.size > 10 && "extras.js" in scripts)
        val owners = LinkedHashMap<String, MutableList<String>>()
        for (s in scripts) {
            val f = File(folder(), s)
            assertTrue("script do index.html não existe: $s", f.isFile)
            for (name in TopLevelNames.of(f.readText()).toSet()) owners.getOrPut(name) { ArrayList() } += s
        }
        val repeated = owners.filterValues { it.size > 1 }.map { (n, fs) -> "$n em ${fs.joinToString()}" }
        assertEquals("nome global repetido entre scripts do painel (vale só o do último arquivo)", emptyList<String>(), repeated)
    }

    /** O leitor acha declarações de cima e ignora as de dentro de funções, textos, comentários e regex. */
    @Test fun readerSeesOnlyTopLevel() {
        val js = """
            // function comentada() {}
            /* const tambemNao = 1 */
            async function carregar(d) { function dentro() {} const x = '{'; return /[{]/.test(`a ${'$'}{ {b: 1}.b } }`); }
            const A = 1, B = 2;
            let c;
            var d = { e: function naoConta() {} };
            class Coisa { metodo() { let f; } }
            if (x) { const g = 1; }
            const h = a / 2 / 3; function depoisDaDivisao() {}
        """.trimIndent()
        assertEquals(listOf("carregar", "A", "c", "d", "Coisa", "h", "depoisDaDivisao"), TopLevelNames.of(js))
    }

    @Test fun theOriginalCollisionIsCaught() {
        val a = TopLevelNames.of("async function carregarChaves(dados) { const x = dados; }")
        val b = TopLevelNames.of("async function carregarChaves() { return 1; }")
        assertEquals(listOf("carregarChaves"), a.intersect(b.toSet()).toList())
    }
}

/**
 * Leitor mínimo de JavaScript: só o bastante para achar `function`, `class`, `const`, `let` e `var` na profundidade 0
 * (fora de chaves, parênteses e colchetes), pulando comentários, textos, templates (com ${'$'}{...}) e regex.
 * Só o primeiro nome de `const a = 1, b = 2` entra (o painel não usa vírgula em declarações de cima).
 */
object TopLevelNames {
    private val REGEX_AFTER_WORD = setOf("return", "typeof", "case", "in", "of", "new", "delete", "void", "throw", "else", "do", "instanceof", "yield", "await")

    fun of(src: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        var depth = 0
        // O que veio antes de uma '/': decide entre divisão e regex.
        var prevSignificant = ' '
        var prevWord = ""
        val n = src.length

        fun isIdStart(c: Char) = c.isLetter() || c == '_' || c == '$'
        fun isId(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$'
        fun skipSpaces(from: Int): Int {
            var k = from
            while (k < n) {
                val c = src[k]
                if (c.isWhitespace()) k++
                else if (c == '/' && k + 1 < n && src[k + 1] == '/') { while (k < n && src[k] != '\n') k++ }
                else if (c == '/' && k + 1 < n && src[k + 1] == '*') { val e = src.indexOf("*/", k + 2); k = if (e < 0) n else e + 2 }
                else break
            }
            return k
        }
        fun readId(from: Int): String? {
            if (from >= n || !isIdStart(src[from])) return null
            var k = from
            while (k < n && isId(src[k])) k++
            return src.substring(from, k)
        }
        // Pula um texto entre aspas a partir da aspa de abertura; devolve o índice depois da aspa de fechamento.
        fun skipQuoted(from: Int, q: Char): Int {
            var k = from + 1
            while (k < n && src[k] != q) { if (src[k] == '\\') k++; k++ }
            return k + 1
        }
        // Pula uma regex a partir da '/': respeita classes [...] e escapes.
        fun skipRegex(from: Int): Int {
            var k = from + 1
            var inClass = false
            while (k < n) {
                val c = src[k]
                if (c == '\\') { k += 2; continue }
                if (c == '\n') return k
                if (inClass) { if (c == ']') inClass = false }
                else if (c == '[') inClass = true
                else if (c == '/') { k++; break }
                k++
            }
            while (k < n && isId(src[k])) k++
            return k
        }
        // Template: pula até a crase de fechamento, entrando em cada ${...} com o mesmo leitor (sem contar nomes).
        lateinit var skipTemplate: (Int) -> Int
        fun skipCode(from: Int, untilBrace: Boolean): Int {
            var k = from
            var d = 0
            var prev = ' '
            var word = ""
            while (k < n) {
                val c = src[k]
                when {
                    c == '/' && k + 1 < n && src[k + 1] == '/' -> { while (k < n && src[k] != '\n') k++; continue }
                    c == '/' && k + 1 < n && src[k + 1] == '*' -> { val e = src.indexOf("*/", k + 2); k = if (e < 0) n else e + 2; continue }
                    c == '\'' || c == '"' -> { k = skipQuoted(k, c); prev = 'a'; word = ""; continue }
                    c == '`' -> { k = skipTemplate(k); prev = 'a'; word = ""; continue }
                    c == '/' -> {
                        val regex = !(isId(prev) || prev == ')' || prev == ']') || word in REGEX_AFTER_WORD
                        if (regex) { k = skipRegex(k); prev = 'a'; word = ""; continue }
                    }
                    c == '{' || c == '(' || c == '[' -> d++
                    c == '}' || c == ')' || c == ']' -> { if (d == 0 && untilBrace && c == '}') return k + 1; d-- }
                }
                if (isIdStart(c)) { val w = readId(k)!!; word = w; prev = 'a'; k += w.length; continue }
                if (!c.isWhitespace()) { prev = c; word = "" }
                k++
            }
            return k
        }
        skipTemplate = { from ->
            var k = from + 1
            while (k < n && src[k] != '`') {
                if (src[k] == '\\') k += 2
                else if (src[k] == '$' && k + 1 < n && src[k + 1] == '{') k = skipCode(k + 2, untilBrace = true)
                else k++
            }
            k + 1
        }

        while (i < n) {
            val c = src[i]
            when {
                c == '/' && i + 1 < n && src[i + 1] == '/' -> { while (i < n && src[i] != '\n') i++; continue }
                c == '/' && i + 1 < n && src[i + 1] == '*' -> { val e = src.indexOf("*/", i + 2); i = if (e < 0) n else e + 2; continue }
                c == '\'' || c == '"' -> { i = skipQuoted(i, c); prevSignificant = 'a'; prevWord = ""; continue }
                c == '`' -> { i = skipTemplate(i); prevSignificant = 'a'; prevWord = ""; continue }
                c == '/' -> {
                    val regex = !(isId(prevSignificant) || prevSignificant == ')' || prevSignificant == ']') || prevWord in REGEX_AFTER_WORD
                    if (regex) { i = skipRegex(i); prevSignificant = 'a'; prevWord = ""; continue }
                }
                c == '{' || c == '(' || c == '[' -> depth++
                c == '}' || c == ')' || c == ']' -> depth--
            }
            if (isIdStart(c)) {
                val w = readId(i)!!
                // Palavra inteira (não o fim de outra, nem `x.function`).
                val before = if (i > 0) src[i - 1] else ' '
                if (depth == 0 && before != '.' && w in setOf("function", "class", "const", "let", "var")) {
                    var k = skipSpaces(i + w.length)
                    if (w == "function" && k < n && src[k] == '*') k = skipSpaces(k + 1)
                    val name = readId(k)
                    if (name != null) out += name
                }
                prevWord = w; prevSignificant = 'a'
                i += w.length
                continue
            }
            if (!c.isWhitespace()) { prevSignificant = c; prevWord = "" }
            i++
        }
        return out
    }
}
