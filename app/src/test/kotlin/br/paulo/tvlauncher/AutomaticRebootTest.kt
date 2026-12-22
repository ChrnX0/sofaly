package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.AutomaticRebootRules.LG_WAIT_MS
import br.paulo.tvlauncher.alarm.AutomaticRebootRules.NO_LG_WAIT_MS
import br.paulo.tvlauncher.alarm.AutomaticRebootRules.Step
import br.paulo.tvlauncher.alarm.AutomaticRebootRules.isNextBoot
import br.paulo.tvlauncher.alarm.AutomaticRebootRules.next
import br.paulo.tvlauncher.alarm.AutomaticRebootRules.returnToSleep
import br.paulo.tvlauncher.network.LgNetcast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomaticRebootTest {
    @Test fun soVoltaADormirQuemEstavaDormindo() {
        assertTrue(returnToSleep(screenOn = false, lgOn = false, hour = 15))
        assertFalse(returnToSleep(screenOn = true, lgOn = false, hour = 3))
        assertFalse("LG ligada em outra entrada: alguém está vendo", returnToSleep(screenOn = false, lgOn = true, hour = 3))
    }

    @Test fun semSaberDaLgSoDeMadrugada() {
        assertTrue(returnToSleep(false, null, 22))
        assertTrue(returnToSleep(false, null, 7))
        assertFalse(returnToSleep(false, null, 8))
        assertFalse(returnToSleep(false, null, 21))
    }

    /** A LG com IP novo (DHCP) não responde no antigo: isso não é "desligada" (revisão do #2346). */
    @Test fun lgComIpNovoNaoEDesligada() {
        assertEquals(true, LgNetcast.ligada(responde = false, procuravel = true) { true })
        assertEquals(false, LgNetcast.ligada(responde = false, procuravel = true) { false })
        assertEquals("sem busca, não sabe", null, LgNetcast.ligada(responde = false, procuravel = false) { error("não procura") })
        assertEquals(true, LgNetcast.ligada(responde = true, procuravel = false) { error("não procura") })
        assertTrue(LgNetcast.mesmaFaixa("10.0.5.20", setOf("10.0.5.7")))
        assertFalse(LgNetcast.mesmaFaixa("10.0.5.20", setOf("10.0.6.7")))
        assertTrue(CodeSource.file("AutomaticReboot.kt").readText().contains("VolumeLg.ligada(app)"))
    }

    /** Tecla apertada com a HOME ainda subindo conta; a tela acender sozinha, não (revisão do #2346). */
    @Test fun teclaAntesDoFimDoBootConta() {
        assertTrue(CodeSource.file("ReturnToSleep.kt").readText().contains("used = TvIdle.used"))
        val s = CodeSource.file("AutoDesligar.kt").readText()
        assertTrue(s.contains("ACTION_SCREEN_ON) contarDeNovo()"))
        assertTrue(s.substringAfter("fun atividade() {").substringBefore("}").contains("TvIdle.used = true"))
        assertFalse(s.substringAfter("private fun contarDeNovo() {").substringBefore("\n    }").contains("TvIdle.used"))
    }

    @Test fun aMarcaValeUmaPartida() {
        assertTrue(isNextBoot(41, 42))
        assertFalse(isNextBoot(41, 41))   // o reinício não aconteceu
        assertFalse(isNextBoot(41, 43))   // já houve outra partida
        assertFalse(isNextBoot(0, 1))
    }

    @Test fun esperaALgResponderAntesDeApagar() {
        fun lg(ms: Long, answered: Boolean) = next(ms, lgPaired = true, lgAnswered = answered, used = false, busy = false, screenOn = true)
        assertEquals(Step.WAIT, lg(20_000, false))   // apagar aqui: a LG chega depois e acorda o Chromecast
        assertEquals(Step.SLEEP, lg(28_000, true))
        assertEquals(Step.SLEEP, lg(LG_WAIT_MS, false))   // a LG não acendeu
    }

    @Test fun semLgEsperaSoOsServicos() {
        fun noLg(ms: Long) = next(ms, lgPaired = false, lgAnswered = false, used = false, busy = false, screenOn = true)
        assertEquals(Step.WAIT, noLg(NO_LG_WAIT_MS - 1))
        assertEquals(Step.SLEEP, noLg(NO_LG_WAIT_MS))
    }

    @Test fun naoApagaNaCaraDeNinguem() {
        fun step(ms: Long, used: Boolean = false, busy: Boolean = false, on: Boolean = true) = next(ms, true, true, used, busy, on)
        assertEquals(Step.GIVE_UP, step(5_000, used = true))
        assertEquals(Step.GIVE_UP, step(30_000, busy = true))   // alarme, Cast ou som
        assertEquals(Step.GIVE_UP, step(30_000, on = false))    // já apagou
        // A HOME ainda subindo não conta como ocupada enquanto espera.
        assertEquals(Step.WAIT, next(5_000, true, false, used = false, busy = true, screenOn = true))
    }

    /** Os dois reinícios que a TV decide sozinha passam pela marca; o pedido por uma pessoa, não. */
    @Test fun osReiniciosAutomaticosPassamPelaMarca() {
        for (f in listOf("HistoricoRede.kt", "SofyRepairBeat.kt")) {
            val s = CodeSource.file(f).readText()
            assertTrue(f, s.contains("AutomaticReboot.reboot(app)"))
            assertFalse(f, s.contains("TvOwner.reboot("))
        }
    }
}
