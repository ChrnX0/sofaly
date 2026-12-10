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

    /** Paulo tirou a TV Câmara do catálogo (07/12/2026): todo canal toca pelo YouTube, nenhum tem fluxo próprio. */
    @Test fun semTvCamaraETodoCanalVemDoYoutube() {
        assertNull(LiveChannels.byId("tv-camara"))
        assertTrue(LiveChannels.ALL.none { it.name.contains("Câmara", ignoreCase = true) })
        assertTrue(LiveChannels.ALL.all { it.youtubeId.startsWith("UC") })
        val c = LiveChannels.byId("record-news")!!
        assertEquals("@recordnews", c.youtubePath)
        assertEquals("vnd.youtube://www.youtube.com/@recordnews/live?feature=applinks", LiveChannels.youtubeAppUri(c))
    }

    @Test fun estadosDoPlayerTemNome() {
        assertEquals("tocando", LiveChannels.stateName(1)); assertEquals("pausado", LiveChannels.stateName(2))
        assertEquals("estado-9", LiveChannels.stateName(9))
    }

    @Test fun canaisQueRecusamIncorporacaoAbremDiretoNoApp() {
        // Erro 150 (dono bloqueia o player embutido): conferido na Sala em 02/12 (5 canais) e SBT e Record News em 10/12;
        // o mesmo sinal (embed/live_stream) apontou também Euronews English, ABC News Live, WION e RTVE.
        val esperados = setOf("sbt", "record-news", "cnn-brasil", "sbt-news", "jovem-pan-news", "euronews", "sky-news", "abc-news-live", "wion", "rtve-noticias", "nasa")
        assertEquals(esperados, LiveChannels.ALL.filter { !it.embeds }.map { it.id }.toSet())
        // Quem não embute nunca deve ter o player montado: a tela vai direto ao app do YouTube.
        for (id in esperados) assertTrue(LiveChannels.youtubeAppUri(LiveChannels.byId(id)!!).startsWith("vnd.youtube://"))
    }

    @Test fun recusaDoDonoFicaLembradaPorUmaSemana() {
        val c = LiveChannels.byId("al-jazeera")!!
        val agora = 1_000_000_000_000L
        assertTrue(LiveChannels.opensEmbedded(c, 0L, agora))                                    // nunca recusou
        assertFalse(LiveChannels.opensEmbedded(c, agora - 1_000, agora))                       // recusou há 1 s
        assertFalse(LiveChannels.opensEmbedded(c, agora - LiveChannels.REFUSAL_TTL_MS + 1, agora))
        assertTrue(LiveChannels.opensEmbedded(c, agora - LiveChannels.REFUSAL_TTL_MS, agora))  // venceu: tenta de novo
        assertTrue(LiveChannels.opensEmbedded(c, agora + 3_600_000, agora))                    // relógio voltou atrás (ClockAge)
        assertFalse(LiveChannels.opensEmbedded(LiveChannels.byId("nasa")!!, 0L, agora))        // lista fixa manda
        assertEquals("live_recusa_al-jazeera", LiveChannels.refusalKey(c))
        // Só a recusa do dono fica lembrada; o 153 (Referer, defeito nosso) não.
        assertTrue(LiveChannels.ownerRefuses(101)); assertTrue(LiveChannels.ownerRefuses(150))
        assertFalse(LiveChannels.ownerRefuses(153)); assertFalse(LiveChannels.ownerRefuses(2))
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
