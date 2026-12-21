package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserFavoritesTest {
    @Test fun novoEntraNoComecoESemRepetir() {
        var l = BrowserFavorites.add(emptyList(), "https://g1.globo.com/", "G1")
        l = BrowserFavorites.add(l, "https://example.com/a", "A")
        l = BrowserFavorites.add(l, "https://G1.globo.com#topo", "G1 de novo")
        assertEquals(listOf("G1 de novo", "A"), l.map { it.title })
        assertEquals(2, l.size)
    }

    @Test fun enderecoQueNaoEHttpENaoEntra() {
        assertTrue(BrowserFavorites.add(emptyList(), "javascript:alert(1)", "x").isEmpty())
        assertTrue(BrowserFavorites.add(emptyList(), "file:///sdcard/a.html", "x").isEmpty())
    }

    @Test fun tituloVazioUsaONomeDoSite() {
        val l = BrowserFavorites.add(emptyList(), "https://www.example.com/x", "  ")
        assertEquals(BrowserRules.siteName("https://www.example.com/x"), l.single().title)
    }

    @Test fun removeEAcha() {
        val l = BrowserFavorites.add(emptyList(), "https://a.com/", "A")
        assertTrue(BrowserFavorites.has(l, "https://a.com"))
        assertFalse(BrowserFavorites.has(BrowserFavorites.remove(l, "https://a.com"), "https://a.com/"))
    }

    @Test fun jsonVaiEVolta() {
        val l = BrowserFavorites.add(BrowserFavorites.add(emptyList(), "https://a.com/", "A"), "https://b.com/", "B")
        assertEquals(l, BrowserFavorites.parse(BrowserFavorites.toJson(l)))
    }

    @Test fun textoEstragadoViraListaVazia() {
        assertTrue(BrowserFavorites.parse("não é json").isEmpty())
        assertTrue(BrowserFavorites.parse(null).isEmpty())
        assertTrue(BrowserFavorites.parse("""[{"u":"javascript:x","t":"x"}]""").isEmpty())
    }

    @Test fun teto() {
        var l = emptyList<BrowserFavorites.Fav>()
        for (i in 1..BrowserFavorites.MAX + 10) l = BrowserFavorites.add(l, "https://s$i.com/", "S$i")
        assertEquals(BrowserFavorites.MAX, l.size)
        assertEquals("S${BrowserFavorites.MAX + 10}", l.first().title)
    }

    @Test fun tituloNullEEspacosNaUrl() {
        val parsed = BrowserFavorites.parse("""[{"u":"https://g1.globo.com/","t":null}]""")
        assertEquals("g1.globo.com", parsed.single().title)
        val l = BrowserFavorites.add(BrowserFavorites.add(emptyList(), " https://a.com/ ", "A1"), "https://a.com", "A2")
        assertEquals(1, l.size)
        assertEquals("https://a.com", l.single().url)
    }
}
