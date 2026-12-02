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

    /** Caça r25: `ends` null = sem fim marcado; o cartão não pode dizer a validade da mensagem como fim do perigo. */
    @Test fun semEndsOFimNaoEConhecido() {
        val todos = NwsAlerts.parse(real)
        assertTrue(todos.all { !it.endKnown })
        val a = todos.first()
        assertEquals(OfficialAlerts.Span.UNTIL_FURTHER_NOTICE, OfficialAlerts.timing(a, ms("2026-12-02T06:00:00-05:00"), java.time.ZoneId.of("America/New_York")).span)
        assertTrue(NwsAlerts.parse(feature("null")).single().endKnown)
    }

    /** A NWS reedita a cheia (messageType Update) com id e expires novos a cada poucas horas: a chave é a mesma. */
    @Test fun reedicaoDaNwsNaoMostraOCartaoDeNovo() {
        val todos = NwsAlerts.parse(real)
        assertEquals(listOf("KMLB.FL.W.0006", "KMLB.FL.W.0007", "KMLB.FL.W.0010"), todos.map { it.thread })
        val primeira = todos.first()
        val reeditada = real.replace(primeira.id, "urn:oid:nova.mensagem").replace("2026-12-02T11:00:00-05:00", "2026-12-02T23:00:00-05:00")
            .replace("/O.CON.KMLB.FL.W.0006.", "/O.EXT.KMLB.FL.W.0006.")
        val nova = NwsAlerts.parse(reeditada).first { it.thread == primeira.thread }
        assertFalse(nova.id == primeira.id)
        assertFalse(nova.endMs == primeira.endMs)
        assertEquals(OfficialAlerts.key(primeira), OfficialAlerts.key(nova))
        val agora = ms("2026-12-02T12:00:00-05:00")
        assertEquals(null, OfficialAlerts.next(OfficialAlerts.relevant(listOf(nova), cabo.first, cabo.second, agora), setOf(OfficialAlerts.key(primeira))))
    }

    @Test fun comEndsAChaveSegueOPrazo() {
        val a = NwsAlerts.parse(feature("null")).single()
        val b = NwsAlerts.parse(feature("null").replace("11:00:00-06:00", "12:00:00-06:00")).single()
        assertFalse(OfficialAlerts.key(a) == OfficialAlerts.key(b))   // o órgão estendeu o fim: o cartão avisa de novo
    }

    @Test fun pontoVaiComDuasCasas() {
        assertEquals("https://api.weather.gov/alerts/active?point=28.41,-80.88", NwsAlerts.url(28.40612, -80.87977))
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

    /** Revisão r25: sem VTEC, a mensagem nova (sem references) e a sua reedição têm de dar a mesma chave. */
    @Test fun reedicaoSemVtecTemAMesmaChave() {
        val nova = NwsAlerts.parse(feature("null")).single()
        val reedicao = NwsAlerts.parse(feature("null", ""","references":[{"identifier":"urn:x","sent":"2026-12-02T09:55:00-06:00"}]""",
            tipo = "Update").replace("\"id\":\"urn:x\"", "\"id\":\"urn:y\"")).single()
        assertEquals("urn:y", reedicao.id)
        assertEquals("Tornado Warning|urn:x", nova.thread)
        assertEquals(nova.thread, reedicao.thread)
    }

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

    /** Caça r25: a caixa pega Canadá e México; o fuso da TV tira quem não está nos EUA sem calar quem está. */
    @Test fun fusoDaTvTiraCanadaEMexico() {
        assertFalse(OfficialAlerts.inUnitedStates(43.65, -79.38, "America/Toronto"))
        assertFalse(OfficialAlerts.inUnitedStates(45.5, -73.57, "America/Montreal"))
        assertFalse(OfficialAlerts.inUnitedStates(19.43, -99.13, "America/Mexico_City"))
        assertFalse(OfficialAlerts.inUnitedStates(23.13, -82.38, "America/Havana"))
        assertTrue(OfficialAlerts.inUnitedStates(cabo.first, cabo.second, "America/New_York"))
        assertTrue(OfficialAlerts.inUnitedStates(39.77, -86.16, "America/Indiana/Indianapolis"))
        assertTrue(OfficialAlerts.inUnitedStates(21.3, -157.86, "Pacific/Honolulu"))
        assertTrue(OfficialAlerts.inUnitedStates(18.47, -66.1, "America/Puerto_Rico"))
        assertTrue(OfficialAlerts.inUnitedStates(40.7, -74.0, "US/Eastern"))
        // Fuso que não diz o país (UTC, de viagem): fica a caixa.
        assertTrue(OfficialAlerts.inUnitedStates(40.7, -74.0, "UTC"))
        assertTrue(OfficialAlerts.inUnitedStates(40.7, -74.0, "Europe/Lisbon"))
        assertFalse(OfficialAlerts.inUnitedStates(-23.55, -46.63, "America/New_York"))
    }
}
