package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A pílula "Voltar para <canal>" não depende de opção do protetor de tela (15/12/2026): na Sala, com "Quanto falta no
 * protetor de tela" desligado, ela nunca aparecia. O aviso "Começa em" continua seguindo esse interruptor.
 */
class HomePillVoltarTest {
    private val src = CodeSource.file("HomePills.kt").readText()

    private fun corpo(nome: String): String {
        val ini = src.indexOf("private fun MainActivity.$nome(")
        assertTrue("sumiu $nome", ini >= 0)
        val fim = src.indexOf("\nprivate fun ", ini + 1).let { if (it < 0) src.length else it }
        return src.substring(ini, fim)
    }

    @Test fun voltarNaoLeInterruptorDoDescanso() {
        assertFalse("a volta ao canal voltou a depender de uma opção do descanso", "islandOption" in corpo("textoVoltar"))
    }

    @Test fun comecaEmSegueOQuantoFalta() {
        assertTrue("o aviso Começa em deixou de seguir o Quanto falta",
            "SleepingHome.KEY_ISLAND_COUNTDOWN" in corpo("avisoComeca"))
    }
}
