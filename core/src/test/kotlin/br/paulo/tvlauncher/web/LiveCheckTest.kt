package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveCheckTest {
    @Test fun liveNoArTemAssistindoAgora() {
        // Trecho real (02/12/2026) da página /live da Record News.
        val html = """{"viewCount":{"runs":[{"text":"2.128"},{"text":" assistindo agora"}]},"isLive":true}"""
        assertEquals(LiveCheck.State.LIVE, LiveCheck.parse(html))
        assertEquals(LiveCheck.State.LIVE, LiveCheck.parse("""{"viewCount":"1,204 watching now"}"""))
        assertEquals(LiveCheck.State.LIVE, LiveCheck.parse("""{"liveBroadcastDetails":{"isLiveNow":true}}"""))
    }

    @Test fun eventoAgendadoNaoContaComoNoAr() {
        // Trecho real da TV Brasil: "isLive":true na página, mas o evento só começa daqui a 19 horas.
        val html = """{"runs":[{"text":"1 aguardando"}]},"isLive":true,"liveBroadcastDetails":{"isLiveNow":false,"startTimestamp":"2026-12-02T22:00:00+00:00"},"playabilityStatus":{"status":"LIVE_STREAM_OFFLINE"}"""
        assertEquals(LiveCheck.State.SCHEDULED, LiveCheck.parse(html))
        assertEquals(LiveCheck.State.SCHEDULED, LiveCheck.parse("""{"playabilityStatus":{"status":"LIVE_STREAM_OFFLINE"}}"""))
    }

    @Test fun semSinalNenhumOuVazioEForaDoAr() {
        assertEquals(LiveCheck.State.OFFLINE, LiveCheck.parse("<html>canal sem live</html>"))
        assertEquals(LiveCheck.State.OFFLINE, LiveCheck.parse(""))
        assertEquals(LiveCheck.State.OFFLINE, LiveCheck.parse(null))
    }

    @Test fun aoVivoGanhaQuandoAPaginaTrazOsDoisSinais() {
        assertEquals(LiveCheck.State.LIVE, LiveCheck.parse(""""isLiveNow":false ... "text":" assistindo agora""""))
    }

    @Test fun enderecoDaPaginaUsaOHandle() {
        assertEquals("https://www.youtube.com/@CNNbrasil/live", LiveCheck.pageUrl(LiveChannels.byId("cnn-brasil")!!))
    }
}
