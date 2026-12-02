package br.paulo.tvlauncher.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** O catálogo fechado da Casa (o mesmo que IdeiasGrandesTest e CasaSensoresTest conferem pelo CasaHA). */
class HomeAssistantRulesTest {
    @Test fun soOsServicosDoCatalogo() {
        assertEquals("light" to "toggle", HomeAssistantRules.service("light.sala", "alternar"))
        assertEquals("cover" to "open_cover", HomeAssistantRules.service("cover.cortina", "ligar"))
        assertEquals("scene" to "turn_on", HomeAssistantRules.service("scene.cinema", "ligar"))
        assertNull(HomeAssistantRules.service("scene.cinema", "desligar"))
        assertNull(HomeAssistantRules.service("climate.ar", "alternar"))
        assertNull(HomeAssistantRules.service("lock.porta", "ligar"))
        assertNull(HomeAssistantRules.service("light.sala/../x", "ligar"))
    }

    @Test fun idSoMinusculoComPonto() {
        assertTrue(HomeAssistantRules.isValidId("light.sala"))
        assertFalse(HomeAssistantRules.isValidId("Light.Sala"))
        assertFalse(HomeAssistantRules.isValidId("light."))
    }
}
