package br.paulo.tvlauncher

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * App do celular (celular/src/main/res): toda língua tem todas as strings do inglês (04/12/2026).
 * Achado da auditoria: 14 línguas não tinham as 5 strings de "Ver juntos" (cel_juntar_*) e caíam em inglês no meio
 * de um texto traduzido. Strings marcadas translatable="false" ficam de fora; os marcadores %1$s/%2$s têm de bater
 * com os do inglês (um a mais ou a menos derruba o app em tempo de execução).
 */
class CelularTraducoesTest {
    private val raiz: File = listOf(".", "..").map(::File).first { File(it, "celular/src/main/res").isDirectory }
    private val res = File(raiz, "celular/src/main/res")
    private val reString = Regex("""<string name="([^"]+)"([^>]*)>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
    private val reMarca = Regex("""%\d\$[sd]|%[sd]""")

    private fun carrega(pasta: String): Map<String, String> =
        (File(res, pasta).listFiles { f -> f.name.endsWith(".xml") } ?: emptyArray()).flatMap { f ->
            reString.findAll(f.readText()).filter { "translatable=\"false\"" !in it.groupValues[2] }
                .map { it.groupValues[1] to it.groupValues[3] }.toList()
        }.toMap()

    @Test fun todasAsLinguasTemTodasAsStrings() {
        val base = carrega("values")
        assertTrue("poucas strings no inglês: ${base.size}", base.size >= 90)
        val pastas = res.listFiles { f -> f.isDirectory && f.name.startsWith("values-") && carrega(f.name).isNotEmpty() }!!.map { it.name }.sorted()
        assertTrue("faltam línguas: ${pastas.size}", pastas.size >= 27)
        val erros = ArrayList<String>()
        for (p in pastas) {
            val t = carrega(p)
            val faltam = base.keys.filter { it !in t }
            if (faltam.isNotEmpty()) erros += "$p: faltam ${faltam.joinToString()}"
            for ((k, v) in t) {
                val b = base[k] ?: continue
                if (reMarca.findAll(v).map { it.value }.sorted().toList() != reMarca.findAll(b).map { it.value }.sorted().toList())
                    erros += "$p/$k: marcadores diferentes do inglês"
            }
        }
        assertTrue("${erros.size} problema(s) nas traduções do celular:\n" + erros.joinToString("\n"), erros.isEmpty())
    }
}
