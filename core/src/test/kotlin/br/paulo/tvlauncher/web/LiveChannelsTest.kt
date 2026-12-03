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
        assertEquals(listOf("cnn-brasil", "sbt-news", "jovem-pan-news", "sky-news", "nasa"), LiveChannels.ALL.filter { !it.embeds }.map { it.id })
        assertTrue(LiveChannels.ALL.filter { it.hls != null }.all { it.embeds })
    }

    @Test fun todoCanalTemPaisELinguaBemFormados() {
        for (c in LiveChannels.ALL) {
            assertTrue(c.id, c.country == null || Regex("[a-z]{2}").matches(c.country!!))
            assertTrue(c.id, Regex("[a-z]{2}").matches(c.lang))
        }
    }

    @Test fun ordemPoePaisDaTvPrimeiroDepoisALingua() {
        val br = LiveChannels.ordered("BR", "pt")
        assertEquals(LiveChannels.ALL.size, br.size)
        val brasileiros = LiveChannels.ALL.filter { it.country == "br" }
        assertEquals(brasileiros, br.take(brasileiros.size))          // os do Brasil em cima, na ordem do catálogo
        assertEquals("euronews-pt", br[brasileiros.size].id)           // depois o que fala português
        // Portugal não tem canal próprio: a Euronews em português sobe para o topo; o resto mantém a ordem.
        assertEquals("euronews-pt", LiveChannels.ordered("PT", "pt").first { it.country != "br" }.id)
        assertEquals(LiveChannels.ALL.filter { it.lang == "pt" }, LiveChannels.ordered("PT", "pt").take(LiveChannels.ALL.count { it.lang == "pt" }))
        // Sem país nem língua: a ordem do catálogo.
        assertEquals(LiveChannels.ALL, LiveChannels.ordered(null, null))
        assertEquals(LiveChannels.ALL, LiveChannels.ordered("", ""))
    }

    @Test fun filtroDePais() {
        val escolhas = LiveChannels.countryChoices("US", "en")
        assertEquals("us", escolhas.first())
        assertTrue(LiveChannels.INTERNATIONAL in escolhas)
        assertEquals(escolhas.size, escolhas.toSet().size)
        assertTrue(LiveChannels.filtered("br", "US", "en").all { it.country == "br" })
        assertTrue(LiveChannels.filtered(LiveChannels.INTERNATIONAL, "US", "en").all { it.country == null })
        assertEquals(LiveChannels.ordered("US", "en"), LiveChannels.filtered(LiveChannels.ALL_COUNTRIES, "US", "en"))
        // Escolha guardada de um país que saiu do catálogo: mostra todos, não uma tela vazia.
        assertEquals(LiveChannels.ordered("US", "en"), LiveChannels.filtered("zz", "US", "en"))
        // Cada canal aparece em exatamente uma escolha.
        assertEquals(LiveChannels.ALL.size, escolhas.sumOf { LiveChannels.filtered(it, "US", "en").size })
    }
}
