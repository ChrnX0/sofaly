package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserCrashTest {
    @Test fun primeirasQuedasRecarregam() {
        var t = BrowserCrash.record(emptyList(), 1_000)
        assertTrue(BrowserCrash.reload(t))
        t = BrowserCrash.record(t, 5_000)
        assertTrue(BrowserCrash.reload(t))
    }

    @Test fun paginaQueCaiSemPararParaDeRecarregar() {
        var t = emptyList<Long>()
        repeat(BrowserCrash.MAX_RELOADS) { t = BrowserCrash.record(t, 1_000L + it) }
        t = BrowserCrash.record(t, 2_000)
        assertFalse(BrowserCrash.reload(t))
    }

    @Test fun quedasAntigasSaemDaJanela() {
        var t = emptyList<Long>()
        repeat(5) { t = BrowserCrash.record(t, 1_000L + it) }
        t = BrowserCrash.record(t, 1_000 + BrowserCrash.WINDOW_MS + 10)
        assertEquals(1, t.size)
        assertTrue(BrowserCrash.reload(t))
    }

    @Test fun relogioQueVoltouDescartaAsDeAntes() {
        val t = BrowserCrash.record(listOf(50_000L, 60_000L), 10_000)
        assertEquals(listOf(10_000L), t)
    }
}
