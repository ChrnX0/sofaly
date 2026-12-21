package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As pílulas do topo moram em HomePillViews (refatoração G, 07/12/2026): a MainActivity não volta a declará-las soltas. */
class HomePillViewsTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val pilulas get() = CodeSource.file("HomePillViews.kt").readText()
    private val antigos = listOf("avisos", "cortadas", "pilulaAlarme", "txtAlarme", "pilulaTimer", "txtTimer", "pilulaVencimento",
        "txtVencimento", "pilulaJogo", "txtJogo", "pilulaAniversario", "txtAniversario", "pilulaCotacao", "txtCotacao",
        "pilulaLembreteCasa", "txtLembreteCasa", "pilulaContagem", "txtContagem", "pilulaServico", "txtServico")
    private val novos = listOf("avisos", "cortadas", "alarme", "txtAlarme", "timer", "txtTimer", "vencimento", "txtVencimento",
        "jogo", "txtJogo", "aniversario", "txtAniversario", "cotacao", "txtCotacao", "lembreteCasa", "txtLembreteCasa",
        "contagem", "txtContagem", "servico", "txtServico")

    @Test fun aMainActivityNaoDeclaraAsPilulas() {
        val soltos = antigos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("pílulas na MainActivity (vão em HomePillViews): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val pilulas = br.paulo.tvlauncher.home.HomePillViews()"))
        for (c in novos) assertTrue("$c em HomePillViews", Regex("""\b(?:var|val) $c\b""").containsMatchIn(pilulas))
    }
}
