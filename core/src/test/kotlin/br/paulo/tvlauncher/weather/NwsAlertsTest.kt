package br.paulo.tvlauncher.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

/** NwsAlerts (OfficialAlerts.kt): resposta REAL da NWS de 02/12/2026 (3 Flood Warnings da Flórida, sem zonas e referências). */
class NwsAlertsTest {
    private val real = javaClass.getResourceAsStream("/weather/nws-alerts-2026-12-02.json")!!.bufferedReader().readText()
    private fun ms(iso: String) = OffsetDateTime.parse(iso).toInstant().toEpochMilli()
    private val cabo = 28.406 to -80.88      // dentro do polígono do primeiro aviso (conferido em Python)
    private val miami = 25.76 to -80.19      // fora dos três

    @Test fun respostaRealTemTresAvisosSevero() {
        val todos = NwsAlerts.parse(real)
        assertEquals(3, todos.size)
        assertTrue(todos.all { it.source == "NWS" && it.title == "Flood Warning" && it.level == AlertLevel.SEVERE })
        assertTrue(todos.all { !it.preFiltered && it.areas.isNotEmpty() })
    }

    @Test fun semEndsValeExpires() {
        val a = NwsAlerts.parse(real).first()
        assertEquals(ms("2026-12-01T20:06:00-05:00"), a.startMs)
        assertEquals(ms("2026-12-02T11:00:00-05:00"), a.endMs)
    }

    @Test fun soCobreQuemEstaDentroDoPoligono() {
        val agora = ms("2026-12-02T06:00:00-05:00")
        val aqui = OfficialAlerts.relevant(NwsAlerts.parse(real), cabo.first, cabo.second, agora)
        assertEquals(1, aqui.size)
        assertTrue(OfficialAlerts.relevant(NwsAlerts.parse(real), miami.first, miami.second, agora).isEmpty())
    }

    @Test fun avisoQueExpirouSai() {
        val depois = ms("2026-12-02T12:00:00-05:00")
        assertTrue(OfficialAlerts.relevant(NwsAlerts.parse(real), cabo.first, cabo.second, depois).isEmpty())
    }

    private fun feature(geometry: String, extra: String = "", status: String = "Actual", tipo: String = "Alert") =
        """{"features":[{"geometry":$geometry,"properties":{"id":"urn:x","event":"Tornado Warning","severity":"Extreme","status":"$status","messageType":"$tipo","onset":"2026-12-02T10:00:00-06:00","ends":"2026-12-02T11:00:00-06:00","description":"d","instruction":"i"$extra}}]}"""

    @Test fun semDesenhoDaAreaConfiaNoFiltroPorPonto() {
        val a = NwsAlerts.parse(feature("null")).single()
        assertTrue(a.preFiltered)
        assertEquals(AlertLevel.EXTREME, a.level)
        assertTrue(a.covers(10.0, 10.0))
        assertEquals(listOf("i"), a.instructions)
    }

    @Test fun cancelamentoETesteNaoEntram() {
        assertTrue(NwsAlerts.parse(feature("null", tipo = "Cancel")).isEmpty())
        assertTrue(NwsAlerts.parse(feature("null", status = "Test")).isEmpty())
    }

    @Test fun lixoNaoQuebra() {
        assertTrue(NwsAlerts.parse("").isEmpty())
        assertTrue(NwsAlerts.parse("{}").isEmpty())
        assertTrue(NwsAlerts.parse("""{"features":[null,1,{"properties":{}}]}""").isEmpty())
    }

    @Test fun caixaDosEstadosUnidos() {
        assertTrue(OfficialAlerts.inUnitedStates(cabo.first, cabo.second))
        assertTrue(OfficialAlerts.inUnitedStates(61.2, -149.9))   // Anchorage
        assertFalse(OfficialAlerts.inUnitedStates(-23.55, -46.63))
        assertFalse(OfficialAlerts.inUnitedStates(38.7, -9.14))
    }
}
