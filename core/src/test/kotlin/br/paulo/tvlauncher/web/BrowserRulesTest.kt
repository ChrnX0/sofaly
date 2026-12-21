package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserRulesTest {
    @Test fun soHttpEHttpsNavegam() {
        assertTrue(BrowserRules.allowed("https://a.com"))
        assertTrue(BrowserRules.allowed(" HTTP://a.com/x"))
        assertFalse(BrowserRules.allowed("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(BrowserRules.allowed("file:///sdcard/x"))
        assertFalse(BrowserRules.allowed("javascript:alert(1)"))
        assertFalse(BrowserRules.allowed("content://x/y"))
        assertFalse(BrowserRules.allowed("data:text/html,<b>"))
    }

    @Test fun enderecoOuBusca() {
        assertNull(BrowserRules.toUrl("   "))
        assertEquals("https://a.com/x", BrowserRules.toUrl("https://a.com/x"))
        assertEquals("https://g1.globo.com", BrowserRules.toUrl("g1.globo.com"))
        assertEquals("https://exemplo.com/a", BrowserRules.toUrl("exemplo.com/a"))
        assertEquals("https://localhost.lan:8080", BrowserRules.toUrl("localhost.lan:8080"))
        assertEquals(BrowserRules.SEARCH + "receita+de+bolo", BrowserRules.toUrl("receita de bolo"))
        assertEquals(BrowserRules.SEARCH + "gatos", BrowserRules.toUrl("gatos"))
    }

    @Test fun esquemaPerigosoViraBuscaENaoRoda() {
        val r = BrowserRules.toUrl("javascript:alert(1)")!!
        assertTrue(r.startsWith(BrowserRules.SEARCH))
        assertTrue(BrowserRules.allowed(r))
    }

    @Test fun nomeDoSite() {
        assertEquals("a.com", BrowserRules.siteName("https://www.a.com/x?y=1"))
        assertEquals("b.com", BrowserRules.siteName("http://user:pw@b.com:8080/p"))
    }

    @Test fun cursorAceleraEParaNoMaximo() {
        assertEquals(BrowserRules.MIN_STEP, BrowserRules.cursorStep(0))
        assertTrue(BrowserRules.cursorStep(5) > BrowserRules.cursorStep(1))
        assertEquals(BrowserRules.MAX_STEP, BrowserRules.cursorStep(1000))
    }

    @Test fun refererEhSoAOrigem() {
        assertEquals("https://site.com/", BrowserRules.refererOf("https://site.com/a/b?token=1#x"))
        assertEquals("http://site.com:8080/", BrowserRules.refererOf("http://site.com:8080"))
        assertEquals("https://site.com/", BrowserRules.refererOf("https://user:senha@site.com/p"))
    }

    @Test fun refererRecusaEsquemaEstranho() {
        assertEquals(null, BrowserRules.refererOf("file:///sdcard/a.html"))
        assertEquals(null, BrowserRules.refererOf(null))
        assertEquals(null, BrowserRules.refererOf("https:///x"))
    }

    @Test fun versaoDeTvDoYoutube() {
        assertEquals("https://www.youtube.com/tv", BrowserRules.tvVersion("https://www.youtube.com/"))
        assertEquals("https://www.youtube.com/tv", BrowserRules.tvVersion("https://m.youtube.com/feed/trending"))
        assertEquals("https://www.youtube.com/tv#/watch?v=dQw4w9WgXcQ", BrowserRules.tvVersion("https://www.youtube.com/watch?feature=x&v=dQw4w9WgXcQ"))
        assertNull(BrowserRules.tvVersion("https://www.youtube.com/tv"))          // sem laço
        assertNull(BrowserRules.tvVersion("https://www.youtube.com/tv#/watch?v=abcdefg"))
        assertNull(BrowserRules.tvVersion("https://g1.globo.com/"))               // site sem versão de TV
        assertNull(BrowserRules.tvVersion("https://youtube.com.evil.com/"))       // host parecido não vale
        assertNull(BrowserRules.tvVersion("javascript:alert(1)"))
    }

    @Test fun letraEUserAgentPorPagina() {
        assertEquals(BrowserRules.TV_USER_AGENT, BrowserRules.userAgentFor("https://www.youtube.com/tv"))
        assertNull(BrowserRules.userAgentFor("https://www.youtube.com/watch?v=abcdefg"))
        assertNull(BrowserRules.userAgentFor("https://g1.globo.com/"))
        assertEquals(100, BrowserRules.textZoomFor("https://www.youtube.com/tv"))
        assertEquals(125, BrowserRules.textZoomFor("https://g1.globo.com/"))
    }

    @Test fun avisoDeSemCadeado() {
        assertTrue(BrowserRules.semCadeado("http://exemplo.com/login"))
        assertTrue(BrowserRules.semCadeado(" HTTP://exemplo.com"))
        assertFalse(BrowserRules.semCadeado("https://exemplo.com"))
        assertFalse(BrowserRules.semCadeado("https://exemplo.com/?next=http://x.com"))
        assertFalse(BrowserRules.semCadeado(null))
        assertFalse(BrowserRules.semCadeado("javascript:alert(1)"))
    }

    @Test fun refererNaoVazaConsultaOuFragmentoSemBarra() {
        assertEquals("https://site.com/", BrowserRules.refererOf("https://site.com?token=segredo"))
        assertEquals("https://site.com/", BrowserRules.refererOf("https://site.com#segredo"))
        assertEquals("https://evil.com/", BrowserRules.refererOf("https://evil.com\\@site.com"))
    }

    @Test fun siteNameEHostSeguemUltimoArrobaEBarraInvertida() {
        assertEquals("b.com", BrowserRules.siteName("https://a@evil.com@b.com/x"))
        assertEquals("evil.com", BrowserRules.siteName("https://evil.com\\.youtube.com/watch?v=123456"))
        assertNull(BrowserRules.tvVersion("https://evil.com\\.youtube.com/watch?v=123456"))
        assertTrue(BrowserRules.toUrl("site.com\tbusca")!!.startsWith(BrowserRules.SEARCH))
    }
}
