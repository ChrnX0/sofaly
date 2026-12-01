package br.paulo.tvlauncher.observer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteWatchRulesTest {
    private val h = 60 * 60_000L

    @Test fun lePresoOuNada() {
        assertEquals("DISARMED", RemoteWatchRules.parse("  le_connectability_state: DISARMED\n"))
        assertEquals("ARMED", RemoteWatchRules.parse("le_connectability_state=armed"))
        assertNull(RemoteWatchRules.parse("enabled: true\n  state: ON"))   // Chromecast 4K da Sala: o campo não existe
        assertNull(RemoteWatchRules.parse(null))
    }

    @Test fun registraUmaVezPorEpisodioDepoisDoLimite() {
        var p = RemoteWatchRules.avaliar(0, "DISARMED", null, false)
        assertEquals(0L, p.desde); assertFalse(p.registrar)
        p = RemoteWatchRules.avaliar(h / 2, "DISARMING", p.desde, p.jaRegistrado)
        assertFalse(p.registrar)
        p = RemoteWatchRules.avaliar(h, "DISARMED", p.desde, p.jaRegistrado)
        assertTrue(p.registrar)
        p = RemoteWatchRules.avaliar(2 * h, "DISARMED", p.desde, p.jaRegistrado)
        assertFalse(p.registrar)   // mesmo episódio: não repete
    }

    @Test fun voltarAoNormalZeraEFalhaDeLeituraNaoMuda() {
        var p = RemoteWatchRules.avaliar(0, "DISARMED", null, false)
        p = RemoteWatchRules.avaliar(h / 4, null, p.desde, p.jaRegistrado)
        assertEquals(0L, p.desde)
        p = RemoteWatchRules.avaliar(h / 2, "ARMED", p.desde, p.jaRegistrado)
        assertNull(p.desde); assertFalse(p.jaRegistrado)
    }
}
