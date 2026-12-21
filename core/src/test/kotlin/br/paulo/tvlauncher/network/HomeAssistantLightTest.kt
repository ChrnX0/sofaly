package br.paulo.tvlauncher.network

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Brilho, cor e temperatura da luz na tela Casa (ideia 50). Era o CasaCorTest e parte do CasaTelaTest (G, 10/12/2026). */
class HomeAssistantLightTest {
    private fun modos(vararg m: String) = JSONObject().put("supported_color_modes", JSONArray(m.toList()))

    @Test fun tonsPeloModoDeCor() {
        assertEquals(3, HomeAssistantLight.tones("light.sala", modos("color_temp")).size)
        assertEquals(HomeAssistantLight.Tone.values().size, HomeAssistantLight.tones("light.sala", modos("color_temp", "hs")).size)
        assertEquals(HomeAssistantLight.Tone.values().size, HomeAssistantLight.tones("light.sala", modos("xy")).size)
        assertTrue(HomeAssistantLight.tones("light.sala", modos("brightness")).isEmpty())
        assertTrue(HomeAssistantLight.tones("light.sala", JSONObject()).isEmpty())
        assertTrue(HomeAssistantLight.tones("switch.x", modos("hs")).isEmpty())
    }

    @Test fun proximaCorDaAVolta() {
        assertEquals(0, HomeAssistantLight.nextTone(3, -1, +1))
        assertEquals(2, HomeAssistantLight.nextTone(3, -1, -1))
        assertEquals(0, HomeAssistantLight.nextTone(3, 2, +1))
        assertEquals(2, HomeAssistantLight.nextTone(3, 0, -1))
        assertEquals(-1, HomeAssistantLight.nextTone(0, -1, +1))
    }

    @Test fun corpoDoServico() {
        val q = HomeAssistantLight.toneBody("light.sala", HomeAssistantLight.Tone.QUENTE)
        assertEquals(2700, q.getInt("color_temp_kelvin")); assertFalse(q.has("hs_color"))
        val a = HomeAssistantLight.toneBody("light.sala", HomeAssistantLight.Tone.AZUL)
        assertEquals(230, a.getJSONArray("hs_color").getInt(0)); assertEquals(100, a.getJSONArray("hs_color").getInt(1))
        assertEquals("light.sala", a.getString("entity_id"))
    }

    @Test fun brilhoEmPassosDeDez() {
        assertEquals(60, HomeAssistantLight.nextBrightness(55, +1))
        assertEquals(50, HomeAssistantLight.nextBrightness(55, -1))
        assertEquals(70, HomeAssistantLight.nextBrightness(60, +1))
        assertEquals(50, HomeAssistantLight.nextBrightness(60, -1))
        assertEquals(10, HomeAssistantLight.nextBrightness(null, +1))   // apagada: ◀ ▶ acende em 10 %
        assertEquals(0, HomeAssistantLight.nextBrightness(10, -1))      // 10 % e ◀: apaga
        assertEquals(100, HomeAssistantLight.nextBrightness(100, +1))
        assertEquals(0, HomeAssistantLight.nextBrightness(null, -1))
    }

    @Test fun brilhoDoHomeAssistant() {
        assertEquals(100, HomeAssistantLight.brightnessPct(JSONObject().put("brightness", 255)))
        assertEquals(50, HomeAssistantLight.brightnessPct(JSONObject().put("brightness", 128)))
        assertEquals(1, HomeAssistantLight.brightnessPct(JSONObject().put("brightness", 1)))
        assertNull(HomeAssistantLight.brightnessPct(JSONObject().put("brightness", JSONObject.NULL)))
        assertNull(HomeAssistantLight.brightnessPct(JSONObject()))
    }

    @Test fun soLuzComBrilhoERegulavel() {
        assertTrue(HomeAssistantLight.isDimmable("light.sala", modos("brightness")))
        assertTrue(HomeAssistantLight.isDimmable("light.sala", modos("color_temp", "hs")))
        assertFalse(HomeAssistantLight.isDimmable("light.sala", modos("onoff")))
        assertFalse(HomeAssistantLight.isDimmable("switch.cafeteira", modos("brightness")))
        assertTrue(HomeAssistantLight.isDimmable("light.velha", JSONObject().put("brightness", 200)))   // sem a lista de modos
    }
}
