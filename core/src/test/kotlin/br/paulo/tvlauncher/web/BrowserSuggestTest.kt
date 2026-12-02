package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSuggestTest {
    private fun fav(u: String, t: String) = BrowserFavorites.Fav(u, t)
    private fun his(u: String, t: String) = BrowserHistory.Item(u, t)

    @Test fun comecoDoSiteVenceTrechoDoTituloEFavoritoVenceHistorico() {
        val f = listOf(fav("https://www.g1.globo.com/", "g1 notícias"))
        val h = listOf(his("https://exemplo.com/g1", "Todas as notícias do g1"), his("https://g1.com.br/x", "G1 Brasil"))
        val r = BrowserSuggest.sugerir("g1", f, h)
        assertEquals(listOf("https://www.g1.globo.com/", "https://g1.com.br/x", "https://exemplo.com/g1"), r.map { it.url })
    }

    @Test fun achaPeloTituloQuandoOSiteNaoTemOTexto() {
        val r = BrowserSuggest.sugerir("tempo", emptyList(), listOf(his("https://clima.org/", "Previsão do Tempo")))
        assertEquals(1, r.size)
    }

    @Test fun semRepetirAMesmaPaginaELimiteDeCinco() {
        val h = (1..9).map { his("https://site$it.com/", "Site $it") } + his("https://site1.com/#topo", "Site 1 de novo")
        val r = BrowserSuggest.sugerir("site", emptyList(), h)
        assertEquals(BrowserSuggest.MAX, r.size)
        assertEquals(r.size, r.map { BrowserFavorites.key(it.url) }.toSet().size)
        assertEquals("https://site1.com/", r.first().url)   // a primeira versão da página fica
    }

    @Test fun poucasLetrasEnderecoCompletoOuEspacoNaoSugerem() {
        val h = listOf(his("https://g1.globo.com/", "g1"))
        assertTrue(BrowserSuggest.sugerir("g", emptyList(), h).isEmpty())
        assertTrue(BrowserSuggest.sugerir("", emptyList(), h).isEmpty())
        assertTrue(BrowserSuggest.sugerir("https://g1", emptyList(), h).isEmpty())
        assertTrue(BrowserSuggest.sugerir("g1 globo", emptyList(), h).isEmpty())
    }

    @Test fun maiusculaNaoImporta() {
        assertEquals(1, BrowserSuggest.sugerir("  G1 ", emptyList(), listOf(his("https://G1.Globo.com/", "x"))).size)
    }
}
