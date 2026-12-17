package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserKidsTest {
    private val lista = setOf("turmadamonica.com.br", "youtube.com")

    @Test fun siteIgualOuSubdominioLibera() {
        assertTrue(BrowserKids.allows(lista, "https://www.turmadamonica.com.br/jogos"))
        assertTrue(BrowserKids.allows(lista, "https://TURMADAMONICA.com.br"))
        assertTrue(BrowserKids.allows(lista, "https://jogos.turmadamonica.com.br/a?b=1"))
    }

    @Test fun parecidoNaoLibera() {
        assertFalse(BrowserKids.allows(lista, "https://turmadamonica.com.br.golpe.net/"))
        assertFalse(BrowserKids.allows(lista, "https://meuyoutube.com/"))
        assertFalse(BrowserKids.allows(lista, "https://youtube.com@evil.com/"))
        assertFalse(BrowserKids.allows(lista, "https://g1.globo.com/"))
    }

    // Revisão 02/12/2026: o Chromium lê "\\" como "/" e vale o último "@"; a lista tem que ler o mesmo site que ele abre.
    @Test fun enderecoQueOChromiumLeDiferenteNaoLibera() {
        assertFalse(BrowserKids.allows(lista, "https://evil.com\\.youtube.com"))
        assertFalse(BrowserKids.allows(lista, "https://evil.com\\@turmadamonica.com.br/"))
        assertFalse(BrowserKids.allows(lista, "https://a@youtube.com@evil.com/"))
        assertFalse(BrowserKids.allows(lista, "https://evil.com%2F.youtube.com/"))
        assertFalse(BrowserKids.allows(lista, "https://[::1]/youtube.com"))
        assertTrue(BrowserKids.allows(lista, "https://user@www.youtube.com:443/watch?v=1"))
        assertTrue(BrowserKids.allows(lista, "https://youtube.com\\watch"))
    }

    // Redirecionamento aberto e endereço embutido: quem vale é o site de DESTINO. O nome liberado na consulta (?), no
    // fragmento (#) ou no caminho não pode fazer o destino passar; o destino liberado depois de um redirecionamento
    // (youtube.com/redirect?q=...) é lido como o site de quem recebe o pedido, e o filtro roda de novo no destino final
    // (onPageStarted do BrowserActivity). Tabulação e quebra de linha no meio do nome: o Chromium as tira do endereço;
    // aqui o nome com elas vira "sem site" (o lado seguro), nunca o nome liberado.
    @Test fun nomeLiberadoEmbutidoNoEnderecoNaoLibera() {
        assertFalse(BrowserKids.allows(lista, "https://evil.com/?u=https://youtube.com"))
        assertFalse(BrowserKids.allows(lista, "https://evil.com/redirect?url=https%3A%2F%2Fyoutube.com"))
        assertFalse(BrowserKids.allows(lista, "https://evil.com?@youtube.com"))
        assertFalse(BrowserKids.allows(lista, "https://evil.com#@youtube.com"))
        assertFalse(BrowserKids.allows(lista, "https://evil.com:80/@youtube.com"))
        assertFalse(BrowserKids.allows(lista, "https://youtube.com:443@evil.com/"))
        assertFalse(BrowserKids.allows(lista, "https://youtube.com.evil.com/"))
        assertFalse(BrowserKids.allows(lista, "https://evil.com\t.youtube.com/"))
        assertFalse(BrowserKids.allows(lista, "https://evil.com\n.youtube.com/"))
        assertFalse(BrowserKids.allows(lista, "https://youtube.com%00.evil.com/"))
        // O ponto final do nome é o mesmo site (o Chromium abre youtube.com): continua liberado.
        assertTrue(BrowserKids.allows(lista, "https://youtube.com./watch"))
        assertEquals("evil.com", BrowserKids.host("https://evil.com/?u=https://youtube.com"))
    }

    @Test fun esquemaOuEnderecoEstragadoNuncaLibera() {
        assertFalse(BrowserKids.allows(lista, "javascript:alert(1)"))
        assertFalse(BrowserKids.allows(lista, "file:///sdcard/x"))
        assertFalse(BrowserKids.allows(lista, "https://"))
        assertFalse(BrowserKids.allows(emptySet(), "https://youtube.com/"))
    }

    @Test fun liberarEDesfazer() {
        var s = BrowserKids.add(emptySet(), "https://www.g1.globo.com/a")
        assertEquals(setOf("g1.globo.com"), s)
        assertEquals(s, BrowserKids.add(s, "https://g1.globo.com/b"))   // sem repetir
        assertEquals(s, BrowserKids.add(s, "javascript:x"))              // inválido não muda
        s = BrowserKids.remove(s, "www.g1.globo.com")
        assertTrue(s.isEmpty())
        assertNull(BrowserKids.host("ftp://a.com"))
    }

    @Test fun jsonVaiEVoltaEEstragadoFechaTudo() {
        assertEquals(lista, BrowserKids.parse(BrowserKids.toJson(lista)))
        assertTrue(BrowserKids.parse("{x").isEmpty())
        assertTrue(BrowserKids.parse(null).isEmpty())
        assertEquals(setOf("a.com"), BrowserKids.parse("""["www.A.com","semponto",""]"""))
    }

    @Test fun parseTiraEspacoAntesDeWwwERecusaHostInvalido() {
        val parsed = BrowserKids.parse("""["  www.YouTube.com  ","evil.com/path","a.b c",null]""")
        assertEquals(setOf("youtube.com"), parsed)
        assertTrue(BrowserKids.allows(parsed, "https://www.youtube.com/watch?v=1"))
    }

    // ---- quadros de dentro (iframe), achado F7

    private val html = mapOf("Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")

    @Test fun quadroDeSiteForaDaListaNoModoInfantilEhBloqueado() {
        assertTrue(BrowserKids.blocksSubframe(true, lista, "https://jogos-gratis.net/embed", false, html))
        assertTrue(BrowserKids.blocksSubframe(true, lista, "https://jogos-gratis.net/", false, mapOf("sec-fetch-dest" to "iframe")))
    }

    @Test fun quadroDoSiteLiberadoOuSubdominioCarrega() {
        assertFalse(BrowserKids.blocksSubframe(true, lista, "https://www.youtube.com/embed/abc", false, html))
        assertFalse(BrowserKids.blocksSubframe(true, lista, "https://jogos.turmadamonica.com.br/x", false, html))
    }

    @Test fun semModoInfantilOuPaginaPrincipalNuncaBloqueiaAqui() {
        assertFalse(BrowserKids.blocksSubframe(false, lista, "https://jogos-gratis.net/", false, html))
        // A página principal tem o aviso com PIN (shouldOverrideUrlLoading); aqui não pode virar página vazia muda.
        assertFalse(BrowserKids.blocksSubframe(true, lista, "https://jogos-gratis.net/", true, html))
    }

    @Test fun imagemScriptEVideoDeOutroSiteSeguem() {
        assertFalse(BrowserKids.blocksSubframe(true, lista, "https://cdn.outro.net/a.js", false, mapOf("Accept" to "*/*")))
        assertFalse(BrowserKids.blocksSubframe(true, lista, "https://cdn.outro.net/a.png", false, mapOf("Accept" to "image/avif,image/webp,*/*")))
        assertFalse(BrowserKids.blocksSubframe(true, lista, "https://cdn.outro.net/v.m3u8", false, null))
        assertFalse(BrowserKids.blocksSubframe(true, lista, "https://cdn.outro.net/v.mp4", false, emptyMap()))
    }

    @Test fun esquemaQueNaoEhHttpNaoPassaPorAqui() {
        assertFalse(BrowserKids.blocksSubframe(true, lista, "about:blank", false, html))
        assertFalse(BrowserKids.blocksSubframe(true, lista, "data:text/html,oi", false, html))
    }

    @Test fun documentoPeloAcceptOuPeloSecFetchDest() {
        assertTrue(BrowserKids.isDocument(mapOf("ACCEPT" to "application/xhtml+xml")))
        assertTrue(BrowserKids.isDocument(mapOf("Sec-Fetch-Dest" to "document")))
        assertFalse(BrowserKids.isDocument(mapOf("Sec-Fetch-Dest" to "image")))
        assertFalse(BrowserKids.isDocument(mapOf("Accept" to "application/json")))
    }

    // Revisão 02/12/2026 (achado F1): o modo infantil que liga com o navegador na frente.
    @Test fun mudancaDoModoInfantil() {
        assertEquals(BrowserKids.Change.JUST_ON, BrowserKids.change(before = false, now = true))
        assertEquals(BrowserKids.Change.STILL_ON, BrowserKids.change(before = true, now = true))
        assertEquals(BrowserKids.Change.OFF, BrowserKids.change(before = true, now = false))
        assertEquals(BrowserKids.Change.OFF, BrowserKids.change(before = false, now = false))
    }

    @Test fun soOArquivoDasRegrasAcordaATela() {
        assertTrue(BrowserKids.isRulesFile("parental.json"))
        assertFalse(BrowserKids.isRulesFile("parental.json.123456.tmp"))   // o temporário antes de renomear
        assertFalse(BrowserKids.isRulesFile("favoritos.json"))
        assertFalse(BrowserKids.isRulesFile(null))
    }

    // Caça 03/12/2026: a lista de sites saiu das prefs do :browser para um arquivo ao lado das regras, para as
    // Configurações (outro processo) poderem tirar um site; a tela aberta relê quando ele muda.
    @Test fun arquivoDosSitesTambemAcordaATela() {
        assertEquals("browser_kids.json", BrowserKids.SITES_FILE)
        assertTrue(BrowserKids.isRulesFile(BrowserKids.SITES_FILE))
        assertFalse(BrowserKids.isRulesFile("browser_kids.json.123.tmp"))
    }

    // Revisão 02/12/2026: o :browser morto e recriado já no modo infantil não traz o histórico dos pais.
    @Test fun historicoGuardadoSoVoltaSeOModoInfantilNaoMudou() {
        assertTrue(BrowserKids.keepSavedHistories(savedKids = false, kidsNow = false))
        assertTrue(BrowserKids.keepSavedHistories(savedKids = true, kidsNow = true))
        assertTrue(BrowserKids.keepSavedHistories(savedKids = true, kidsNow = false))
        assertFalse(BrowserKids.keepSavedHistories(savedKids = false, kidsNow = true))
        assertFalse(BrowserKids.keepSavedHistories(savedKids = null, kidsNow = true))
        assertTrue(BrowserKids.keepSavedHistories(savedKids = null, kidsNow = false))
    }
}
