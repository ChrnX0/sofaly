package br.paulo.tvlauncher

import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * Regra das telas (23/11/2026, Paulo: "o sistema TODINHO com a mesma coerência"): toda tela usa as peças do Estilo
 * (título, barra de dicas, cores e tamanhos de letra do sistema). Hoje muitas telas ainda fogem disso; a lista do que
 * falta está em `regra-telas/divida.txt`. Este teste é uma catraca: um arquivo pode ter MENOS do que a lista diz,
 * nunca mais, e arquivo novo entra já limpo. Assim a dívida só diminui enquanto as telas vão sendo refeitas.
 */
class RegraTelasTest {
    private val padroes = mapOf(
        // cor escrita à mão em vez de Estilo.TEXTO, SUPERFICIE etc.
        "cor" to Regex("""Color\.parseColor\(|0x[Ff][Ff][0-9A-Fa-f]{6}"""),
        // tamanho de letra escrito à mão em vez de Estilo.Papel
        "letra" to Regex("""textSize\s*=\s*[0-9]|setTextSize\("""),
        // caixa desenhada à mão (contorno, pílula, vidro com fio) em vez de Estilo.caixa / cartao / fundoFocado
        // (padrão das Fileiras em todas as telas, Paulo, 26/11/2026: "faltou uma padronização desse design")
        "caixa" to Regex("""RAIO_PILULA|setStroke\(|Estilo\.vidro\("""),
    )
    private val tela = Regex("""class \w+ *(\([^)]*\))? *: *(Activity|ComponentActivity|FragmentActivity|AppCompatActivity)\(""")

    /**
     * O próprio Estilo fica de fora: é ele que define as cores e letras. StyleList.kt é a lista do Estilo em arquivo
     * próprio (08/12/2026, Refatoração G), e StyleDialog.kt o diálogo e o estado vazio (09/12/2026): o mesmo código que
     * antes morava dentro de Estilo.kt. Em 10/12/2026 o resto foi dividido por assunto: StyleScreen.kt (tela),
     * StyleFocus.kt (foco), StyleCard.kt (cartões) e StyleReader.kt (leitor de tela).
     */
    private val doEstilo = setOf("Estilo.kt", "StyleList.kt", "StyleDialog.kt", "StyleScreen.kt", "StyleFocus.kt", "StyleCard.kt", "StyleReader.kt")

    /** O que cada arquivo tem fora da regra agora (mesma conta que gerou a lista). */
    private fun contar(): Map<String, Int> {
        val r = HashMap<String, Int>()
        CodeSource.all().filter { it.name !in doEstilo }.forEach { f ->
            val s = f.readText()
            padroes.forEach { (tipo, p) -> p.findAll(s).count().takeIf { it > 0 }?.let { r["${f.name} $tipo"] = it } }
            if (tela.containsMatchIn(s)) {
                // Estilo.telaLista e os moldes de 26/11/2026 (ColumnsScreen, CardsScreen) trazem o título. A regra da barra de
                // dicas saiu: Paulo, 26/11/2026, "essas dicas são absolutamente idiotas. remove de tudo".
                val lista = "telaLista(" in s
                // ListWithSheet (01/12/2026): a lista com ficha dos Addons e da Mídia na rede, que traz o tituloTela.
                val molde = "ColumnsScreen(" in s || "CardsScreen(" in s || "ListWithSheet(" in s
                if ("tituloTela" !in s && !lista && !molde) r["${f.name} titulo"] = 1
            }
        }
        return r
    }

    private fun divida(): Map<String, Int> {
        val f = listOf(File("src/test/resources/regra-telas/divida.txt"), File("app/src/test/resources/regra-telas/divida.txt"))
            .first { it.isFile }
        return f.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.associate { l ->
            val p = l.trim().split(Regex("\\s+"))
            "${p[0]} ${p[1]}" to p[2].toInt()
        }
    }

    @Test
    fun telasNaoFogemMaisDaRegra() {
        val base = divida()
        val piorou = contar().filter { (k, n) -> n > (base[k] ?: 0) }
        if (piorou.isNotEmpty()) fail(
            "Tela fora da regra (use Estilo.tituloTela, as cores, os Papéis e as peças caixa/cartao/fundoFocado do Estilo):\n" +
                piorou.entries.sortedBy { it.key }.joinToString("\n") { (k, n) -> "  $k: $n (a lista permite ${base[k] ?: 0})" }
        )
    }
}
