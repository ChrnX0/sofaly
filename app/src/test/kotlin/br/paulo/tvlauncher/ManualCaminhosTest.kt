package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.HelpText
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Manual da Ajuda (assets/help/<pasta>.xml), todos os níveis, nas 28 línguas (04/12/2026, coerência manual × app).
 * O ManualTest só confere a primeira aba depois de "Configurações ›". Aqui cada caminho "A › B › C" do manual em
 * inglês é lido e, no texto da MESMA chave em cada língua, tem de existir o mesmo caminho escrito com os rótulos
 * que o app mostra naquela língua (res/<pasta>/(arquivos .xml), com o mesmo recuo de pasta do Android). Achados da primeira
 * rodada: "Pasta de rede" (o rótulo é "Pasta da rede"), "Aplicativos › Todos os apps" em pt-PT, partícula no meio do
 * caminho (hu "menüben ›", ja "では ›", tr "güç’te ›") e rótulos com outra flexão (cs, da, nb, hi, ko, ru, zh).
 *
 * Fora do teste: o que vem depois de "BACK"/"OK"/"▶" (nome de tecla, não de tela) é conferido sem a tecla; caminhos
 * do painel web ("panel ›") têm os nomes do painel, não do app; segmentos que não são rótulo do app (Finder, Windows)
 * ficam de fora.
 */
class ManualCaminhosTest {
    private val raiz: File = listOf("src/main", "app/src/main").map(::File).first { it.isDirectory }

    private fun des(s: String): String = s.replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    private val reString = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)

    /** Todas as strings de res/<pasta>/(arquivos .xml) (o rótulo da tela vem de qualquer arquivo da pasta). */
    private fun carrega(pasta: String): Map<String, String> {
        val dir = File(raiz, "res/$pasta")
        val arquivos = dir.listFiles { f -> f.name.endsWith(".xml") } ?: return emptyMap()
        return arquivos.flatMap { f -> reString.findAll(f.readText()).map { it.groupValues[1] to des(it.groupValues[2]) }.toList() }.toMap()
    }

    /** Ordem de busca do Android: a pasta da língua, a da língua sem região (pt-PT → pt) e a padrão (inglês). */
    private fun recuo(pasta: String): List<String> = when {
        pasta == "values" -> listOf("values")
        pasta == "values-pt-rPT" -> listOf(pasta, "values-pt", "values")
        else -> listOf(pasta, "values")
    }

    private fun rotulos(pasta: String): Map<String, String> {
        val m = HashMap<String, String>()
        for (p in recuo(pasta).reversed()) m.putAll(carrega(p))
        return m
    }

    /** Título/resumo (res/<pasta>/strings_ajuda.xml) e corpo (assets/help/<pasta>.xml), só chaves aj_*. */
    private fun ajuda(pasta: String): Map<String, String> =
        rotulos(pasta).let { nomes ->
            reString.findAll(File(raiz, "assets/help/$pasta.xml").readText())
                .map { it.groupValues[1] to HelpText.referencias(des(it.groupValues[2])) { r -> nomes.getValue(r) } }
                .filter { it.first.startsWith("aj_") }.toMap()
        }

    private val sep = " › "

    /** Caminhos "A › B › C" de um texto, cada parte escrita como um rótulo conhecido; "?…" quando a parte não é rótulo. */
    private fun cadeias(texto: String, valores: List<String>): List<List<String>> {
        val usados = HashSet<Int>()
        val saida = ArrayList<List<String>>()
        var p = texto.indexOf(sep)
        while (p >= 0) {
            if (p !in usados) {
                val antes = texto.substring(0, p)
                val raizRotulo = valores.firstOrNull { antes.endsWith(it) }
                val segs = ArrayList<String>()
                segs += raizRotulo ?: ("?" + antes.substringAfterLast('\n').substringAfterLast(' '))
                var q = p
                while (texto.startsWith(sep, q)) {
                    usados += q
                    val r = q + sep.length
                    val rot = valores.firstOrNull { texto.startsWith(it, r) && !texto.getOrElse(r + it.length) { ' ' }.isLetter() }
                    if (rot == null) { segs += "?"; break }
                    segs += rot
                    q = r + rot.length
                }
                saida += segs
            }
            p = texto.indexOf(sep, p + 1)
        }
        return saida
    }

    @Test fun caminhosDoManualUsamOsNomesDoAppEmTodasAsLinguas() {
        val en = rotulos("values")
        val porValor = HashMap<String, MutableSet<String>>()
        for ((k, v) in en) if (!k.startsWith("aj_") && v.length in 2..70 && '\n' !in v) porValor.getOrPut(v) { HashSet() }.add(k)
        val valores = porValor.keys.sortedByDescending { it.length }
        val textoEn = ajuda("values")
        // Só os caminhos inteiros reconhecidos; tecla/ator na frente sai e "panel ›" (nomes do painel web) fica de fora.
        val caminhos = textoEn.flatMap { (chave, texto) ->
            cadeias(texto, valores).filter { c -> c.none { it.startsWith("?") } && c[0] != "panel" }
                .map { c -> chave to (if (c[0] in setOf("BACK", "OK", "▶")) c.drop(1) else c) }
        }.filter { it.second.isNotEmpty() }
        assertTrue("poucos caminhos lidos do manual em inglês: ${caminhos.size}", caminhos.size >= 40)

        val erros = ArrayList<String>()
        val pastas = File(raiz, "assets/help").listFiles { f -> f.name.endsWith(".xml") }!!.map { it.name.removeSuffix(".xml") }.sorted()
        assertTrue("faltam línguas no manual: ${pastas.size}", pastas.size >= 28)
        for (pasta in pastas) {
            val rot = rotulos(pasta)
            val textos = ajuda(pasta)
            for ((chave, cadeia) in caminhos) {
                val alternativas = cadeia.map { seg -> porValor[seg]!!.mapNotNull { rot[it] }.toSet() }
                val texto = textos[chave] ?: ""
                val achou = alternativas.none { it.isEmpty() } && Regex(
                    alternativas.joinToString(sep) { a -> "(?:" + a.joinToString("|") { Regex.escape(it) } + ")" }
                ).containsMatchIn(texto)
                if (!achou) erros += "$pasta/$chave: falta o caminho “${cadeia.joinToString(sep)}” com os nomes do app nessa língua " +
                    "(esperado ${alternativas.map { it.firstOrNull() }.joinToString(sep)})"
            }
        }
        assertTrue("${erros.size} caminho(s) do manual fora dos nomes do app:\n" + erros.joinToString("\n"), erros.isEmpty())
    }
}
