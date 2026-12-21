package br.paulo.tvlauncher.privilege

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TestMuteTest {
    private val agora = 1_765_000_000_000L

    @Test fun prazoEmMinutos() {
        assertEquals(agora + 90 * 60_000L, TestMute.until(agora, 90))
    }

    @Test fun zeroOuNegativoTiraAMarca() {
        assertNull(TestMute.until(agora, 0))
        assertNull(TestMute.until(agora, -5))
    }

    @Test fun prazoLimitadoAoTeto() {
        assertEquals(agora + TestMute.MAX_MINUTES * 60_000L, TestMute.until(agora, 10_000))
    }

    @Test fun valeAteOPrazoENaoDepois() {
        val fim = TestMute.until(agora, 30)!!
        assertTrue(TestMute.active(fim, agora))
        assertTrue(TestMute.active(fim, fim - 1))
        assertFalse(TestMute.active(fim, fim))
        assertFalse(TestMute.active(fim, fim + 60_000L))
    }

    @Test fun semMarcaNaoVale() {
        assertFalse(TestMute.active(0L, agora))
    }

    @Test fun relogioAtrasadoNaoDeixaMudoPorDias() {
        // A marca foi gravada com a hora certa; no boot o relógio volta para trás antes de a rede acertar.
        val fim = TestMute.until(agora, 60)!!
        assertFalse(TestMute.active(fim, agora - 24 * 3_600_000L))
    }
}
