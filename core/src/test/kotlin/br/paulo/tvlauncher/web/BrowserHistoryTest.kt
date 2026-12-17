package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserHistoryTest {
    @Test fun maisNovaPrimeiraSemRepetir() {
        var l = emptyList<BrowserHistory.Item>()
        l = BrowserHistory.add(l, "https://a.com/", "A")
        l = BrowserHistory.add(l, "https://b.com/x", "B")
        l = BrowserHistory.add(l, "https://A.com#topo", "A de novo")   // mesma página: sobe e troca o título
        assertEquals(listOf("A de novo", "B"), l.map { it.title })
        assertEquals(2, l.size)
    }

    @Test fun esquemaNaoPermitidoEhIgnoradoETituloVazioUsaOSite() {
        assertTrue(BrowserHistory.add(emptyList(), "javascript:alert(1)", "x").isEmpty())
        assertTrue(BrowserHistory.add(emptyList(), "file:///sdcard/a", "x").isEmpty())
        assertEquals("g1.globo.com", BrowserHistory.add(emptyList(), "https://g1.globo.com/a", " ").single().title)
    }

    @Test fun limiteDe100() {
        var l = emptyList<BrowserHistory.Item>()
        for (i in 1..150) l = BrowserHistory.add(l, "https://s$i.com/", "S$i")
        assertEquals(BrowserHistory.MAX, l.size)
        assertEquals("S150", l.first().title)
    }

    @Test fun jsonVaiEVolta() {
        val l = listOf(BrowserHistory.Item("https://a.com/", "A"), BrowserHistory.Item("https://b.com/", "B"))
        assertEquals(l, BrowserHistory.parse(BrowserHistory.toJson(l)))
        assertTrue(BrowserHistory.parse("{estragado").isEmpty())
        assertTrue(BrowserHistory.parse(null).isEmpty())
        assertEquals(1, BrowserHistory.parse("""[{"u":"javascript:x","t":"x"},{"u":"https://ok.com/","t":""}]""").size)
    }

    @Test fun tituloNullUsaNomeDoSite() {
        val parsed = BrowserHistory.parse("""[{"u":"https://g1.globo.com/a","t":null}]""")
        assertEquals("g1.globo.com", parsed.single().title)
    }
}
