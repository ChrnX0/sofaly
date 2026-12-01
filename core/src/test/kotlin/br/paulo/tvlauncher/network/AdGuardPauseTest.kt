package br.paulo.tvlauncher.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AdGuardPauseTest {
    private val agora = 1_800_000_000_000L

    @Test fun semPausaEstaAtiva() {
        assertSame(AdGuardPause.Estado.Ativa, AdGuardPause.estado(agora, null))
        assertSame(AdGuardPause.Estado.Ativa, AdGuardPause.estado(agora, 0L))
    }

    @Test fun faltaOTempoCerto() {
        val e = AdGuardPause.estado(agora, agora + 90_000L)
        assertTrue(e is AdGuardPause.Estado.Pausada)
        assertEquals(90_000L, (e as AdGuardPause.Estado.Pausada).faltaMs)
        val cheia = AdGuardPause.estado(agora, AdGuardPause.ate(agora))
        assertEquals(AdGuardPause.PAUSA_MS, (cheia as AdGuardPause.Estado.Pausada).faltaMs)
    }

    @Test fun passouDaHoraVence() {
        assertSame(AdGuardPause.Estado.Venceu, AdGuardPause.estado(agora, agora))
        assertSame(AdGuardPause.Estado.Venceu, AdGuardPause.estado(agora, agora - 1L))
    }

    @Test fun relogioVoltandoParaTrasVence() {
        // A pausa foi marcada e o relógio voltou 1 hora: faltaria 1 h 5 min, mais que o teto. Volta a bloquear.
        val ate = AdGuardPause.ate(agora)
        assertSame(AdGuardPause.Estado.Venceu, AdGuardPause.estado(agora - 3_600_000L, ate))
        assertSame(AdGuardPause.Estado.Venceu, AdGuardPause.estado(agora, agora + AdGuardPause.PAUSA_MS + 1L))
    }

    @Test fun duracaoFicaNoTeto() {
        assertEquals(agora + AdGuardPause.PAUSA_MS, AdGuardPause.ate(agora))
        assertEquals(agora + AdGuardPause.PAUSA_MS, AdGuardPause.ate(agora, 24 * 3_600_000L))
        assertEquals(agora + 60_000L, AdGuardPause.ate(agora, -5L))
    }

    @Test fun recuoCresceAteMeiaHoraESemFim() {
        assertEquals(60_000L, AdGuardPause.recuoMs(0))
        assertEquals(120_000L, AdGuardPause.recuoMs(1))
        assertEquals(16 * 60_000L, AdGuardPause.recuoMs(4))
        assertEquals(30 * 60_000L, AdGuardPause.recuoMs(5))
        assertEquals(30 * 60_000L, AdGuardPause.recuoMs(1_000))
        assertEquals(60_000L, AdGuardPause.recuoMs(-3))
    }
}
