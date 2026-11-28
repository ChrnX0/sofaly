package br.paulo.tvlauncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDimRuleTest {
    private val cinco = 5 * 60_000L

    @Test fun antesDoTempoNaoEscurece() {
        assertEquals(0f, HomeDimRule.alpha(cinco - 1, cinco))
        assertEquals(0 to 0, HomeDimRule.shift(cinco - 1, cinco))
    }

    @Test fun entraSuaveESobeAteOMaximo() {
        assertEquals(HomeDimRule.PRIMEIRO, HomeDimRule.alpha(cinco, cinco))
        val meio = HomeDimRule.alpha(cinco + HomeDimRule.RAMP_MS / 2, cinco)
        assertTrue(meio > HomeDimRule.PRIMEIRO && meio < HomeDimRule.MAXIMO)
        assertEquals(HomeDimRule.MAXIMO, HomeDimRule.alpha(cinco + HomeDimRule.RAMP_MS, cinco))
        assertEquals(HomeDimRule.MAXIMO, HomeDimRule.alpha(cinco + 10 * HomeDimRule.RAMP_MS, cinco))
    }

    @Test fun relogioApagaMasFicaLegivel() {
        assertEquals(1f, HomeDimRule.relogio(0, cinco))
        assertEquals(1f, HomeDimRule.relogio(cinco, cinco), 0.001f)
        assertEquals(HomeDimRule.RELOGIO_MIN, HomeDimRule.relogio(cinco + HomeDimRule.RAMP_MS, cinco), 0.001f)
    }

    @Test fun escureceAteAHoraDeDesligar() {
        val tres = 180 * 60_000L
        assertEquals(tres - cinco, HomeDimRule.rampa(cinco, tres))
        assertEquals(HomeDimRule.RAMP_MS, HomeDimRule.rampa(cinco, 0))
        assertEquals(HomeDimRule.RAMP_MIN_MS, HomeDimRule.rampa(cinco, cinco + 60_000L))
        val r = HomeDimRule.rampa(cinco, tres)
        assertEquals(HomeDimRule.MAXIMO, HomeDimRule.alpha(tres, cinco, r))
        assertTrue(HomeDimRule.alpha(tres / 2, cinco, r) < HomeDimRule.MAXIMO)
    }

    @Test fun descansoNuncaNaoEscurece() {
        assertEquals(0f, HomeDimRule.alpha(Long.MAX_VALUE / 2, Int.MAX_VALUE.toLong()))
        assertEquals(0f, HomeDimRule.alpha(cinco * 10, 0))
    }

    @Test fun deslocamentoGiraEFicaPequeno() {
        val vistos = (0 until 9).map { HomeDimRule.shift(cinco + it * HomeDimRule.SHIFT_EVERY_MS, cinco) }.toSet()
        assertEquals(9, vistos.size)
        assertTrue(vistos.all { (x, y) -> x in -1..1 && y in -1..1 })
    }
}
