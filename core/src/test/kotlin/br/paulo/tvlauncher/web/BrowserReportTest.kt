package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserReportTest {
    @Test fun semNadaFicaParado() {
        assertTrue(BrowserReport().line(5).startsWith("estado=parado url=- "))
    }

    @Test fun paginaQueCarregaDizProntoEOTempo() {
        val r = BrowserReport()
        r.pageStarted("https://www.bbc.com/", 1000); r.progress(40)
        assertTrue(r.line(1500).contains("estado=carregando") && r.line(1500).contains("ms=500"))
        r.pageFinished("https://www.bbc.com/", "BBC", 3200)
        val l = r.line(9000, 262144)
        assertTrue(l, l.contains("estado=pronto") && l.contains("ms=2200") && l.contains("progresso=100") && l.contains("titulo=BBC") && l.contains("pssMb=256"))
    }

    @Test fun erroDeRedeSoContaNoQuadroPrincipal() {
        val r = BrowserReport()
        r.pageStarted("https://x.test/", 0)
        r.networkError(-2, "net::ERR_NAME_NOT_RESOLVED", mainFrame = false)
        assertTrue(r.line(1).contains("erro=-"))
        r.networkError(-2, "net::ERR_NAME_NOT_RESOLVED", mainFrame = true)
        assertTrue(r.line(1).contains("estado=erro") && r.line(1).contains("erro=-2 net::ERR_NAME_NOT_RESOLVED"))
    }

    @Test fun httpAcimaDe400ContaEOkNao() {
        val r = BrowserReport(); r.pageStarted("https://x.test/", 0)
        r.httpError(200, true); assertTrue(r.line(1).contains("http=-"))
        r.httpError(403, true); assertTrue(r.line(1).contains("estado=http") && r.line(1).contains("http=403"))
    }

    @Test fun paginaNovaZeraOQueERaDaAnterior() {
        val r = BrowserReport()
        r.pageStarted("https://a.test/", 0); r.networkError(-6, "x", true); r.videos(listOf("https://a/v.mp4"))
        r.pageStarted("https://b.test/", 10)
        val l = r.line(11)
        assertTrue(l, l.contains("erro=-") && l.contains("videos=0") && l.contains("url=https://b.test/"))
    }

    @Test fun contaVideosPorTipoDrmETelaCheia() {
        val r = BrowserReport()
        r.videos(listOf("https://a/x.m3u8", "https://a/y.m3u8", "https://a/z.mp4", "https://a/pagina"))
        r.drm(true); r.drm(false); r.drm(true); r.fullscreen(true); r.fullscreen(false); r.fullscreen(true); r.tabs(3)
        val l = r.line(1)
        assertTrue(l, l.contains("videos=2HLS+1MP4") && l.contains("drm=2/1") && l.contains("telaCheia=2/1") && l.contains("abas=3"))
    }

    @Test fun tituloLongoELinhaQuebradaFicamEmUmaLinhaSo() {
        val r = BrowserReport(); r.pageStarted("https://x/", 0); r.pageFinished("https://x/", "a\nb" + "c".repeat(100), 1)
        assertEquals(1, r.line(2).lines().size)
    }
}
