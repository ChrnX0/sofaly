package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveChannelsTest {
    @Test fun catalogoTemIdsEYoutubeIdsUnicosEBemFormados() {
        assertEquals(LiveChannels.ALL.size, LiveChannels.ALL.map { it.id }.toSet().size)
        assertEquals(LiveChannels.ALL.size, LiveChannels.ALL.map { it.youtubeId }.toSet().size)
        for (c in LiveChannels.ALL) {
            assertTrue(c.id, Regex("[a-z0-9-]+").matches(c.id))
            assertTrue(c.youtubeId, Regex("UC[\\w-]{22}").matches(c.youtubeId))
            c.handle?.let { assertTrue(it, Regex("[\\w.-]+").matches(it)) }
        }
    }

    @Test fun achaPeloIdSemSerEnganadoPorEspacoOuNulo() {
        assertEquals("Record News", LiveChannels.byId(" record-news ")?.name)
        assertNull(LiveChannels.byId("nao-existe"))
        assertNull(LiveChannels.byId(null))
    }

    @Test fun embedUsaOCanalDoYoutubeEPedeAApiDePlayer() {
        val c = LiveChannels.byId("record-news")!!
        val url = LiveChannels.embedUrl(c)
        assertTrue(url.startsWith("https://www.youtube.com/embed/live_stream?channel=${c.youtubeId}"))
        assertTrue(url.contains("enablejsapi=1"))
    }

    @Test fun paginaNaoTemNadaPorCimaDoPlayerEAvisaOsErros() {
        val html = LiveChannels.embedHtml(LiveChannels.byId("cnn-brasil")!!)
        assertTrue(html.contains("<iframe id=\"p\""))
        assertTrue(html.contains("SofalyLive.erro"))
        assertTrue(html.contains("SofalyLive.estado"))
        // Regra do YouTube: nenhum elemento sobreposto ao player (só o iframe e os scripts no corpo).
        assertEquals(1, Regex("<iframe").findAll(html).count())
        assertFalse(html.contains("<div"))
    }

    @Test fun appDoYoutubeUsaOMesmoEnderecoDaPaginaLive() {
        assertEquals("vnd.youtube://www.youtube.com/@recordnews/live?feature=applinks", LiveChannels.youtubeAppUri(LiveChannels.byId("record-news")!!))
    }

    @Test fun soCaiParaOAppNosErrosDeEmbutir() {
        assertTrue(LiveChannels.fallsBack(101)); assertTrue(LiveChannels.fallsBack(150)); assertTrue(LiveChannels.fallsBack(153))
        assertFalse(LiveChannels.fallsBack(2)); assertFalse(LiveChannels.fallsBack(5)); assertFalse(LiveChannels.fallsBack(100))
    }

    @Test fun tvCamaraTocaPeloFluxoOficialEOsOutrosPeloYoutube() {
        val c = LiveChannels.byId("tv-camara")!!
        assertEquals("https://stream3.camara.gov.br/tv1/manifest.m3u8", c.hls)
        assertEquals("channel/UC-ZkSRh-7UEuwXJQ9UMCFJA", c.youtubePath)
        assertEquals("vnd.youtube://www.youtube.com/channel/UC-ZkSRh-7UEuwXJQ9UMCFJA/live?feature=applinks", LiveChannels.youtubeAppUri(c))
        assertEquals(listOf("tv-camara"), LiveChannels.ALL.filter { it.hls != null }.map { it.id })
        assertTrue(LiveChannels.ALL.filter { it.hls != null }.all { it.hls!!.startsWith("https://") })
    }

    @Test fun estadosDoPlayerTemNome() {
        assertEquals("tocando", LiveChannels.stateName(1)); assertEquals("pausado", LiveChannels.stateName(2))
        assertEquals("estado-9", LiveChannels.stateName(9))
    }

    @Test fun soOsSeisComErro150NaSalaAbremDiretoNoApp() {
        assertEquals(listOf("cnn-brasil", "sbt-news", "jovem-pan-news", "canal-gov", "sky-news", "nasa"), LiveChannels.ALL.filter { !it.embeds }.map { it.id })
        assertTrue(LiveChannels.ALL.filter { it.hls != null }.all { it.embeds })
    }
}
