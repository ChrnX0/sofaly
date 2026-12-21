package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserTabsTest {
    private val a = "https://g1.globo.com/"
    private val b = "https://pt.wikipedia.org/wiki/Brasil"

    @Test fun comecaComUmaAbaAtiva() {
        val s = BrowserTabs.start(a)
        assertEquals(1, s.tabs.size); assertEquals(a, s.active.url); assertEquals(1, s.activeId)
    }

    @Test fun abrirCriaAbaNovaAtivaESemMexerNasOutras() {
        val s = BrowserTabs.open(BrowserTabs.start(a), b)!!
        assertEquals(listOf(a, b), s.tabs.map { it.url }); assertEquals(b, s.active.url)
        assertEquals(3, s.nextId)
    }

    @Test fun noLimiteNaoAbreEDevolveNullSemApagarNada() {
        var s = BrowserTabs.start(a)
        repeat(BrowserTabs.MAX - 1) { s = BrowserTabs.open(s, b)!! }
        assertEquals(BrowserTabs.MAX, s.tabs.size)
        assertNull(BrowserTabs.open(s, a))
    }

    @Test fun updateSoMudaAAtivaEIgnoraEnderecoQueNaoEhHttp() {
        var s = BrowserTabs.open(BrowserTabs.start(a), b)!!
        s = BrowserTabs.update(s, "https://bbc.com/news", "BBC News")
        assertEquals(a, s.tabs[0].url); assertEquals("BBC News", s.tabs[1].title)
        assertEquals(s, BrowserTabs.update(s, "javascript:alert(1)", "x"))
        assertEquals(s, BrowserTabs.update(s, "about:blank", "x"))
    }

    @Test fun tituloVazioFicaComONomeDoSite() {
        val s = BrowserTabs.update(BrowserTabs.start(a), b, "  ")
        assertEquals(BrowserRules.siteName(b), s.active.title)
    }

    @Test fun selectTrocaESoAceitaIdQueExiste() {
        val s = BrowserTabs.open(BrowserTabs.start(a), b)!!
        assertEquals(1, BrowserTabs.select(s, 1).activeId)
        assertEquals(s, BrowserTabs.select(s, 99))
    }

    @Test fun fecharAAtivaPassaParaAVizinhaDaDireitaOuDaEsquerdaSeForAUltima() {
        var s = BrowserTabs.start(a)
        s = BrowserTabs.open(s, b)!!; s = BrowserTabs.open(s, "https://bbc.com/")!!   // ids 1,2,3; ativa 3
        s = BrowserTabs.select(s, 2)
        val sem2 = BrowserTabs.close(s, 2)
        assertEquals(listOf(1, 3), sem2.tabs.map { it.id }); assertEquals(3, sem2.activeId)
        val sem3 = BrowserTabs.close(BrowserTabs.select(s, 3), 3)
        assertEquals(2, sem3.activeId)
    }

    @Test fun fecharUmaNaoAtivaNaoMudaAAtivaEAUltimaNaoFecha() {
        val s = BrowserTabs.open(BrowserTabs.start(a), b)!!   // ativa 2
        val t = BrowserTabs.close(s, 1)
        assertEquals(listOf(2), t.tabs.map { it.id }); assertEquals(2, t.activeId)
        assertEquals(t, BrowserTabs.close(t, 2))
        assertEquals(s, BrowserTabs.close(s, 99))
    }

    @Test fun idFechadoNuncaVolta() {
        var s = BrowserTabs.open(BrowserTabs.start(a), b)!!
        s = BrowserTabs.close(s, 2)
        s = BrowserTabs.open(s, b)!!
        assertTrue(s.tabs.map { it.id }.toSet().size == s.tabs.size); assertEquals(3, s.activeId)
    }

    // ---- guardar e voltar (onSaveInstanceState), achado F4

    @Test fun jsonIdaEVoltaMantemAbasAtivaEProximoId() {
        var s = BrowserTabs.open(BrowserTabs.start(a), b)!!
        s = BrowserTabs.update(s, b, "Brasil – Wikipédia")
        s = BrowserTabs.select(s, 1)
        s = BrowserTabs.close(BrowserTabs.open(s, a)!!, 3)
        val volta = BrowserTabs.fromJson(BrowserTabs.toJson(s))
        assertEquals(s, volta)
        assertEquals(4, volta!!.nextId)   // id fechado não volta depois de recriar a tela
    }

    @Test fun jsonEstragadoOuIncoerenteViraNull() {
        assertNull(BrowserTabs.fromJson(null))
        assertNull(BrowserTabs.fromJson(""))
        assertNull(BrowserTabs.fromJson("{oi"))
        assertNull(BrowserTabs.fromJson("""{"active":1,"next":2,"tabs":[]}"""))
        assertNull(BrowserTabs.fromJson("""{"active":9,"next":2,"tabs":[{"id":1,"url":"$a","title":"g1"}]}"""))
        assertNull(BrowserTabs.fromJson("""{"active":1,"next":3,"tabs":[{"id":1,"url":"$a"},{"id":1,"url":"$b"}]}"""))
        assertNull(BrowserTabs.fromJson("""{"active":1,"next":2,"tabs":[{"id":1,"url":"javascript:alert(1)","title":"x"}]}"""))
    }

    @Test fun jsonSemProximoOuComProximoBaixoCorrige() {
        val s = BrowserTabs.fromJson("""{"active":5,"next":1,"tabs":[{"id":5,"url":"$a","title":""}]}""")!!
        assertEquals(6, s.nextId)
        assertEquals("g1.globo.com", s.active.title)   // título vazio vira o nome do site
    }

    @Test fun jsonComMaisQueOMaximoFicaNasPrimeiras() {
        val abas = (1..BrowserTabs.MAX + 2).joinToString(",") { """{"id":$it,"url":"$a","title":"t$it"}""" }
        val s = BrowserTabs.fromJson("""{"active":1,"next":99,"tabs":[$abas]}""")!!
        assertEquals(BrowserTabs.MAX, s.tabs.size)
        assertTrue(s.tabs.all { it.id <= BrowserTabs.MAX })
    }

    @Test fun jsonComTituloNullUsaNomeDoSiteEIdMaximoEhRecusado() {
        val s = BrowserTabs.fromJson("""{"active":1,"next":2,"tabs":[{"id":1,"url":"$a","title":null}]}""")!!
        assertEquals("g1.globo.com", s.active.title)
        assertNull(BrowserTabs.fromJson("""{"active":${Int.MAX_VALUE},"next":${Int.MAX_VALUE},"tabs":[{"id":${Int.MAX_VALUE},"url":"$a","title":"x"}]}"""))
    }
}
