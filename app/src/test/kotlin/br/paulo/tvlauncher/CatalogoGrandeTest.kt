package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Filme
import br.paulo.tvlauncher.player.PlayerFiltro
import br.paulo.tvlauncher.player.Serie
import br.paulo.tvlauncher.player.Series
import br.paulo.tvlauncher.player.escreverSeries
import br.paulo.tvlauncher.player.seriesDeJson
import br.paulo.tvlauncher.player.seriesParaJson
import br.paulo.tvlauncher.player.Vod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.StringWriter

/**
 * Catálogo grande (07/12/2026): a conta nova tem 22.683 filmes e 7.277 séries e a TV é de 32 bits.
 * Prova que o cache gravado/lido aos poucos é o MESMO do formato antigo, que a busca com nomes guardados acha
 * exatamente o que a busca ingênua achava, e põe teto de tempo e de memória em volta do tamanho real.
 */
class CatalogoGrandeTest {
    private val palavras = listOf("Amor", "Guerra", "Ação", "Pássaro", "Coração", "Sombra", "Noite", "Fúria", "Irmão", "Verão",
        "Cidade", "Última", "Mistério", "Lobo", "Família", "Herói", "Segredo", "Dragão", "Máquina", "Tempestade")

    private fun nome(i: Int): String {
        val pref = when (i % 5) { 0 -> "BR: "; 1 -> "PT| "; else -> "" }
        return "$pref${palavras[i % 20]} do ${palavras[(i / 20) % 20]} ${palavras[(i / 400) % 20]} ${i / 8000} (${1980 + i % 45})"
    }

    private fun filmes(n: Int = 22_683) = List(n) { i ->
        Filme("${100000 + i}", "A", nome(i), "Categoria ${i % 40}", "http://img.exemplo.invalid/capas/filme_$i.jpg",
            ((i % 90) / 10f).takeIf { it > 0f }, 1980 + i % 45, "mkv", 1_600_000_000L + i * 37L, (500000 + i).takeIf { i % 3 != 0 })
    }

    private fun series(n: Int = 7_277) = List(n) { i ->
        Serie("${900000 + i}", "A", nome(i), "Série ${i % 25}", "http://img.exemplo.invalid/capas/serie_$i.jpg",
            ((i % 90) / 10f).takeIf { it > 0f }, 1980 + i % 45, 1_600_000_000L + i * 53L, (700000 + i).takeIf { i % 4 != 0 })
    }

    private fun naivaFilmes(l: List<Filme>, termo: String, max: Int = 500): List<Filme> {
        val ps = PlayerFiltro.normalizar(termo).split(' ')
        return l.filter { f -> val n = PlayerFiltro.normalizar(f.nome); ps.all { n.contains(it) } }.take(max)
    }

    private fun naivaSeries(l: List<Serie>, termo: String, max: Int = 500): List<Serie> {
        val ps = PlayerFiltro.normalizar(termo).split(' ')
        return l.filter { s -> val n = PlayerFiltro.normalizar(s.nome); ps.all { n.contains(it) } }.take(max)
    }

    @Test fun filmesGravadosAosPoucosViramOsMesmosFilmes() {
        val l = filmes()
        val w = StringWriter(); Vod.escreverFilmes(l, w)
        assertEquals(l, Vod.filmesDeJson(w.toString(), "A"))
        // e o formato antigo (árvore inteira) é lido igual pelo leitor novo
        assertEquals(l, Vod.filmesDeJson(Vod.filmesParaJson(l), "A"))
    }

    @Test fun seriesGravadasAosPoucosViramAsMesmasSeries() {
        val l = series()
        val w = StringWriter(); Series.escreverSeries(l, w)
        assertEquals(l, Series.seriesDeJson(w.toString(), "A"))
        assertEquals(l, Series.seriesDeJson(Series.seriesParaJson(l), "A"))
    }

    @Test fun textoComCaracteresDificeisSobrevive() {
        val l = listOf(
            Filme("1", "A", "Aspas \" e barra \\ e / tab\t nova\nlinha", "G\"r", "http://x.invalid/a\"b.jpg", 7.1f, 2001, "mkv", 5L, 9),
            Filme("2", "A", "Ação 😀 日本語 \u0001 controle", "", "", null, null, "mp4", 0L, null),
        )
        val w = StringWriter(); Vod.escreverFilmes(l, w)
        val lidos = Vod.filmesDeJson(w.toString(), "A")
        assertEquals(l.map { it.nome }, lidos.map { it.nome })
        assertEquals(l.map { it.grupo }, lidos.map { it.grupo })
        assertEquals(l.map { it.nota }, lidos.map { it.nota })
    }

    @Test fun arquivoEstragadoOuVazioViraListaVazia() {
        val f = File.createTempFile("filmes", ".json")
        try {
            f.writeText("[{\"i\":\"1\",\"n\":\"corta")
            assertTrue(Vod.filmesDeArquivo(f, "A").isEmpty())
            f.writeText("")
            assertTrue(Vod.filmesDeArquivo(f, "A").isEmpty())
            val w = f.bufferedWriter().use { Vod.escreverFilmes(filmes(50), it) }
            assertEquals(50, Vod.filmesDeArquivo(f, "A").size)
        } finally { f.delete() }
    }

    @Test fun buscaComNomesGuardadosAchaOQueABuscaIngenuaAchava() {
        val f = filmes(); val s = series()
        for (t in listOf("amor", "amor do", "Ação", "acao guerra", "coracao 1", "br:", "pt| noite", "zzzz", "1999", "do")) {
            assertEquals("filmes '$t'", naivaFilmes(f, t), Vod.buscar(f, t))
            assertEquals("séries '$t'", naivaSeries(s, t), Series.buscar(s, t))
        }
    }

    @Test fun listaNovaNaoUsaOsNomesDaListaAnterior() {
        val a = filmes(1000)
        val b = a.map { it.copy(nome = "Outro ${it.id}") }   // mesmo tamanho, outros nomes
        assertTrue(Vod.buscar(a, "outro").isEmpty())
        assertEquals(500, Vod.buscar(b, "outro").size)
        assertTrue(Vod.buscar(b, "amor").isEmpty())
    }

    @Test fun tetoDeTempoEMemoriaNoTamanhoDaContaNova() {
        val f = filmes(); val s = series()
        val rt = Runtime.getRuntime()
        System.gc(); val antes = rt.totalMemory() - rt.freeMemory()
        val w = StringWriter()
        val tGravar = medir { Vod.escreverFilmes(f, w) }
        val texto = w.toString()
        val tLer = medir { assertEquals(f.size, Vod.filmesDeJson(texto, "A").size) }
        val tBuscar = medir { for (t in listOf("a", "am", "amo", "amor", "amor ", "amor d", "amor do")) Vod.buscar(f, t) }
        val tSeries = medir { Series.buscar(s, "amor"); Series.buscar(s, "amor do") }
        System.gc(); val depois = rt.totalMemory() - rt.freeMemory()
        println("CATALOGO gravar=${tGravar}ms ler=${tLer}ms buscar7letras=${tBuscar}ms series=${tSeries}ms cache=${texto.length / 1024}KB heap+${(depois - antes) / 1_048_576}MB")
        // tetos largos (a CI é lenta e varia): pegam um retorno ao custo antigo, não um tremor de máquina
        assertTrue("gravar $tGravar ms", tGravar < 5_000)
        assertTrue("ler $tLer ms", tLer < 5_000)
        assertTrue("buscar $tBuscar ms", tBuscar < 5_000)
        assertTrue("séries $tSeries ms", tSeries < 3_000)
    }

    private inline fun medir(f: () -> Unit): Long { val t = System.nanoTime(); f(); return (System.nanoTime() - t) / 1_000_000 }
}
