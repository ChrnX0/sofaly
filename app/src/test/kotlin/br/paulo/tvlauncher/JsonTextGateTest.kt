package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Texto de JSON só se lê com `optText` (JsonText.kt, 21/12/2026): o `optString` do Android devolve o texto "null" para um
 * `null` do JSON. O defeito voltava a cada arquivo novo; este portão fecha a causa no app, nos módulos e no celular.
 */
class JsonTextGateTest {
    private val proibido = Regex("""\boptString\b""")

    private fun fontes() = CodeSource.all() +
        File(CodeSource.repo, "celular/src/main/kotlin").walkTopDown() +
        File(CodeSource.repo, "relay-core/src/main/kotlin").walkTopDown()

    @Test fun nenhumOptStringNoCodigo() {
        val arquivos = fontes().filter { it.isFile && it.name.endsWith(".kt") }.toList()
        assertTrue("o portão não achou o celular", arquivos.any { it.path.replace('\\', '/').contains("/celular/") })
        val achados = arquivos.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l ->
                val t = l.trimStart()
                if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) null
                else if (proibido.containsMatchIn(l.substringBefore(" //"))) "${f.name}:${i + 1}: $t" else null
            }
        }
        assertTrue("Use optText (br.paulo.tvlauncher.optText) no lugar de optString:\n" + achados.joinToString("\n"), achados.isEmpty())
    }
}
