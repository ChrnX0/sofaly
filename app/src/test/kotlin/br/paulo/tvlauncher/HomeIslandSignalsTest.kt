package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Os sinais da Ilha moram em HomeIslandSignals.kt (refatoração G, 14/12/2026): o que ela lê fora da thread da tela e o
 * trilho que desenha os indicadores. HomeIsland.kt fica com a montagem da pílula. Guarda para não voltarem nem se espalharem.
 */
class HomeIslandSignalsTest {
    private val sinais = listOf(
        "internal fun MainActivity.lerFontesIlha()", "internal fun MainActivity.foneLigado()",
        "internal fun MainActivity.pintarTrilho(",
    )

    @Test fun osSinaisMoramNumArquivoSo() {
        val ilha = CodeSource.file("HomeIsland.kt").readText()
        val s = CodeSource.file("HomeIslandSignals.kt").readText()
        sinais.forEach {
            assertTrue("sumiu dos sinais: $it", it in s)
            assertFalse("voltou para HomeIsland.kt: $it", it in ilha)
        }
        assertTrue("o botão do evento fica com a montagem", "internal fun MainActivity.botaoDoEvento(" in ilha)
    }

    @Test fun lerFontesAindaFechaComOsIndicadores() {
        val ler = CodeSource.file("HomeIslandSignals.kt").readText()
            .substringAfter("internal fun MainActivity.lerFontesIlha()").substringBefore("\n}")
        assertTrue("os indicadores saem da leitura", ler.trimEnd().endsWith("ilha.indicadores = ind"))
        assertTrue("o fone continua entre os indicadores", "if (foneLigado()) ind += BarraIlha.Indicador.FONE" in ler)
    }

    @Test fun oTrilhoUsaUmCinzaSo() {
        val trilho = CodeSource.file("HomeIslandSignals.kt").readText()
            .substringAfter("internal fun MainActivity.pintarTrilho(").substringBefore("\n}")
        assertEquals("lua, pessoa e fone com o mesmo cinza", 3, Regex("ILHA_TRILHO_CINZA").findAll(trilho).count())
        assertFalse("o literal não volta para o trilho", "0xFFD9D5CF" in trilho)
    }
}
