package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserZoomTest {
    @Test fun passosSobemEDescemENasPontasFicam() {
        assertEquals(150, BrowserZoom.passo(125, true))
        assertEquals(100, BrowserZoom.passo(125, false))
        assertEquals(100, BrowserZoom.passo(100, false))
        assertEquals(250, BrowserZoom.passo(250, true))
        assertEquals(175, BrowserZoom.passo(160, true))   // 160 está mais perto de 150: o vizinho de cima é 175
    }

    @Test fun siteIgnoraWwwPortaECaixaEEsquemaRuim() {
        assertEquals("g1.globo.com", BrowserZoom.site("https://G1.Globo.com:8443/a?b#c"))
        assertEquals("youtube.com", BrowserZoom.site("https://www.youtube.com/tv"))
        assertEquals("", BrowserZoom.site("javascript:alert(1)"))
        assertEquals("", BrowserZoom.site("file:///sdcard/a"))
    }

    @Test fun semEscolhaVaiARegraDeSempre() {
        assertEquals(BrowserRules.TEXT_ZOOM, BrowserZoom.para(emptyMap(), "https://g1.globo.com/"))
        assertEquals(100, BrowserZoom.para(emptyMap(), "https://www.youtube.com/tv"))
    }

    @Test fun escolhaFicaNoSiteEVaiParaAsOutrasPaginasDele() {
        val m = BrowserZoom.guardar(emptyMap(), "https://www.g1.globo.com/a", 175)
        assertEquals(175, BrowserZoom.para(m, "https://g1.globo.com/outra"))
        assertEquals(BrowserRules.TEXT_ZOOM, BrowserZoom.para(m, "https://bbc.com/"))
    }

    @Test fun voltarAoPadraoApagaALinhaEValorEstranhoNaoEntra() {
        var m = BrowserZoom.guardar(emptyMap(), "https://a.com/", 200)
        m = BrowserZoom.guardar(m, "https://a.com/", BrowserRules.TEXT_ZOOM)
        assertTrue(m.isEmpty())
        assertTrue(BrowserZoom.guardar(emptyMap(), "https://a.com/", 137).isEmpty())
        assertTrue(BrowserZoom.guardar(emptyMap(), "javascript:x", 150).isEmpty())
    }

    @Test fun listaTemLimiteESaiOMaisAntigo() {
        var m = emptyMap<String, Int>()
        for (i in 1..(BrowserZoom.MAX_SITES + 20)) m = BrowserZoom.guardar(m, "https://s$i.com/", 200)
        assertEquals(BrowserZoom.MAX_SITES, m.size)
        assertTrue("s1.com" !in m)
        assertTrue("s${BrowserZoom.MAX_SITES + 20}.com" in m)
    }

    @Test fun jsonVaiEVoltaEEstragadoViraVazio() {
        val m = mapOf("a.com" to 150, "b.com" to 200)
        assertEquals(m, BrowserZoom.parse(BrowserZoom.toJson(m)))
        assertTrue(BrowserZoom.parse("{estragado").isEmpty())
        assertTrue(BrowserZoom.parse(null).isEmpty())
        assertEquals(mapOf("ok.com" to 150), BrowserZoom.parse("""{"ok.com":150,"ruim.com":137,"":200}"""))
    }

    @Test fun siteComBarraInvertidaUltimoArrobaEParseComTeto() {
        assertEquals("b.com", BrowserZoom.site("https://a@evil.com@www.b.com/x"))
        assertEquals("evil.com", BrowserZoom.site("https://evil.com\\.youtube.com/tv"))
        val muitos = (1..(BrowserZoom.MAX_SITES + 25)).joinToString(",", "{", "}") { "\"s$it.com\":150" }
        assertEquals(BrowserZoom.MAX_SITES, BrowserZoom.parse(muitos).size)
    }
}
