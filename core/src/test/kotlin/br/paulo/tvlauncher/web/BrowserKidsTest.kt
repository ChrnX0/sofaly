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
}
