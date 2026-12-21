package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Episodio
import br.paulo.tvlauncher.player.FichaSerie
import br.paulo.tvlauncher.player.Filme
import br.paulo.tvlauncher.player.HistoricoEstavel
import br.paulo.tvlauncher.player.HistoricoEstavel.Livro
import br.paulo.tvlauncher.player.Posicao
import br.paulo.tvlauncher.player.ProgressoSerie
import br.paulo.tvlauncher.player.Serie
import br.paulo.tvlauncher.player.Series
import br.paulo.tvlauncher.player.UltimoEpisodio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O histórico sobrevive à troca de conta IPTV (07/12/2026, Sala): a conta velha some (ou outra entra) e o "Continuar" e
 * os "Assistidos" voltam, casados por TMDB ou por nome+ano. Dados inventados.
 */
class HistoricoEstavelTest {
    private val min = 60_000L
    private fun filme(conta: String, id: String, nome: String, ano: Int? = null, tmdb: Int? = null) = Filme(id, conta, nome, ano = ano, tmdb = tmdb)
    private fun serie(conta: String, id: String, nome: String, ano: Int? = null, tmdb: Int? = null) = Serie(id, conta, nome, ano = ano, tmdb = tmdb)
    private fun ep(id: String, t: Int, n: Int) = Episodio(id, t, n, "Ep $n")
    private fun ficha(vararg eps: Episodio) = FichaSerie(temporadas = eps.groupBy { it.temporada }.toSortedMap())

    @Test fun filmeVistoNaContaVelhaApareceNaContaNova() {
        val livro = Livro()
        val velhos = listOf(filme("A", "10", "BR: O Grande Filme (2019)", 2019))
        val parou = Posicao(30 * min, 100 * min, 1000L)
        HistoricoEstavel.filmes(livro, velhos, mapOf("A:f10" to parou))
        // Conta nova, outro provedor: outro id, outro prefixo de país, o mesmo título.
        val novos = listOf(filme("B", "9001", "PT| O Grande Filme", 2019))
        val r = HistoricoEstavel.filmes(livro, novos, emptyMap())
        assertEquals(mapOf("B:f9001" to parou), r.novos)
        assertTrue(r.mudou)
    }

    @Test fun cadaContaRecebeUmaVezSo() {
        val livro = Livro()
        HistoricoEstavel.filmes(livro, listOf(filme("A", "10", "Filme X", 2020)), mapOf("A:f10" to Posicao(20 * min, 90 * min, 5L)))
        val cat = listOf(filme("B", "7", "Filme X", 2020))
        val primeira = HistoricoEstavel.filmes(livro, cat, emptyMap())
        assertEquals(1, primeira.novos.size)
        // A pessoa tirou do Continuar na conta nova: a próxima passada não traz de volta.
        val segunda = HistoricoEstavel.filmes(livro, cat, emptyMap())
        assertTrue(segunda.novos.isEmpty())
    }

    @Test fun oQueAContaJaTemNaoEhSobrescrito() {
        val livro = Livro()
        HistoricoEstavel.filmes(livro, listOf(filme("A", "10", "Filme X", 2020)), mapOf("A:f10" to Posicao(20 * min, 90 * min, 5L)))
        val propria = Posicao(70 * min, 90 * min, 9L)
        val r = HistoricoEstavel.filmes(livro, listOf(filme("B", "7", "Filme X", 2020)), mapOf("B:f7" to propria))
        assertTrue(r.novos.isEmpty())
    }

    @Test fun tmdbCasaTitulosComNomesDiferentes() {
        val livro = Livro()
        HistoricoEstavel.filmes(livro, listOf(filme("A", "1", "Parasite", 2019, tmdb = 496243)), mapOf("A:f1" to Posicao(5 * min, 120 * min, 3L)))
        val r = HistoricoEstavel.filmes(livro, listOf(filme("B", "2", "Parasita", 2019, tmdb = 496243)), emptyMap())
        assertEquals(setOf("B:f2"), r.novos.keys)
    }

    @Test fun refilmagemComOutroAnoNaoCasa() {
        val livro = Livro()
        HistoricoEstavel.filmes(livro, listOf(filme("A", "1", "Scarface", 1983)), mapOf("A:f1" to Posicao(50 * min, 160 * min, 3L)))
        val r = HistoricoEstavel.filmes(livro, listOf(filme("B", "2", "Scarface", 1932)), emptyMap())
        assertTrue(r.novos.isEmpty())
        // TMDB diferente dos dois lados também barra, mesmo com o mesmo nome.
        val livro2 = Livro()
        HistoricoEstavel.filmes(livro2, listOf(filme("A", "1", "Dune", tmdb = 438631)), mapOf("A:f1" to Posicao(50 * min, 150 * min, 3L)))
        assertTrue(HistoricoEstavel.filmes(livro2, listOf(filme("B", "2", "Dune", tmdb = 841)), emptyMap()).novos.isEmpty())
    }

    @Test fun anoQueFaltaNumLadoNaoBarra() {
        val livro = Livro()
        HistoricoEstavel.filmes(livro, listOf(filme("A", "1", "Filme Sem Ano")), mapOf("A:f1" to Posicao(50 * min, 100 * min, 3L)))
        val r = HistoricoEstavel.filmes(livro, listOf(filme("B", "2", "Filme Sem Ano", 2018)), emptyMap())
        assertEquals(setOf("B:f2"), r.novos.keys)
    }

    @Test fun desfazerNaContaDeOrigemTiraDoLivro() {
        val livro = Livro()
        val a = listOf(filme("A", "1", "Filme X", 2020))
        HistoricoEstavel.filmes(livro, a, mapOf("A:f1" to Posicao(50 * min, 100 * min, 3L)))
        // "Tirar do Continuar" na conta A: a posição some e a entrada também.
        HistoricoEstavel.filmes(livro, a, emptyMap())
        assertTrue(livro.todas().isEmpty())
        // E uma conta nova depois não recebe nada.
        assertTrue(HistoricoEstavel.filmes(livro, listOf(filme("B", "2", "Filme X", 2020)), emptyMap()).novos.isEmpty())
    }

    @Test fun contaApagadaNaoApagaOLivro() {
        val livro = Livro()
        HistoricoEstavel.filmes(livro, listOf(filme("A", "1", "Filme X", 2020)), mapOf("A:f1" to Posicao(50 * min, 100 * min, 3L)))
        // A conta A saiu: o catálogo de agora é só o da B, e a posição órfã de A ainda está no arquivo.
        val r = HistoricoEstavel.filmes(livro, listOf(filme("B", "2", "Filme X", 2020)), mapOf("A:f1" to Posicao(50 * min, 100 * min, 3L)))
        assertEquals(setOf("B:f2"), r.novos.keys)
        assertEquals(1, livro.todas().size)
    }

    @Test fun veioTrechoPequenoNaoEntra() {
        val livro = Livro()
        val r = HistoricoEstavel.filmes(livro, listOf(filme("A", "1", "Filme X", 2020)), mapOf("A:f1" to Posicao(20_000L, 100 * min, 3L)))
        assertTrue(livro.todas().isEmpty()); assertTrue(r.novos.isEmpty())
    }

    @Test fun serieContinuaEFicaAssistidaNaContaNova() {
        val livro = Livro()
        val velha = listOf(serie("A", "5", "BR: A Série (2021)", 2021))
        val ultimo = UltimoEpisodio("55", 2, 3, "Ep 3", "mkv", 777L)
        val progresso = ProgressoSerie(10, 10, 100L, concluidaCom = 10, temporadasConcluida = 2, temporadas = 2)
        HistoricoEstavel.series(livro, velha, mapOf("A:s5" to ultimo), mapOf("A:s5" to progresso))
        val nova = listOf(serie("B", "88", "A Série", 2021))
        val r = HistoricoEstavel.series(livro, nova, emptyMap(), emptyMap())
        assertEquals(ultimo, r.novos.ultimos["B:s88"])
        assertEquals(progresso, r.novos.progresso["B:s88"])
        // O Assistidos e o Continuar leem estes mapas.
        assertEquals(nova, Series.assistidos(nova, r.novos.ultimos, emptyMap(), r.novos.progresso))
    }

    @Test fun sugestaoAchaOEpisodioPorTemporadaENumeroNaContaNova() {
        val f = ficha(ep("901", 1, 1), ep("902", 1, 2), ep("903", 2, 1))
        // O id guardado é da conta antiga ("55"): não existe aqui, mas T2E1 sim.
        val ultimo = UltimoEpisodio("55", 2, 1, "Ep 1", "mp4", 1L)
        val meio = mapOf("B:e903" to Posicao(10 * min, 40 * min, 5L))
        val s = Series.sugestao(f, "B", ultimo, meio)!!
        assertEquals("903", s.first.id); assertTrue(s.second)
    }

    @Test fun episodiosVistosVoltamPelaTemporadaENumero() {
        val livro = Livro()
        val velha = serie("A", "5", "A Série", 2021)
        val fVelha = ficha(ep("11", 1, 1), ep("12", 1, 2), ep("13", 1, 3))
        val vistoNaVelha = mapOf("A:e11" to Posicao(40 * min, 40 * min, 10L), "A:e12" to Posicao(40 * min, 41 * min, 11L), "A:e13" to Posicao(5 * min, 40 * min, 12L))
        val a = HistoricoEstavel.episodios(livro, velha, fVelha, vistoNaVelha)
        assertTrue(a.mudou); assertTrue(a.novos.isEmpty())
        val nova = serie("B", "70", "A Série", 2021)
        val fNova = ficha(ep("801", 1, 1), ep("802", 1, 2), ep("803", 1, 3), ep("804", 1, 4))
        val r = HistoricoEstavel.episodios(livro, nova, fNova, emptyMap())
        assertEquals(setOf("B:e801", "B:e802", "B:e803"), r.novos.keys)
        assertEquals(vistoNaVelha["A:e11"], r.novos["B:e801"])
        // O episódio que a pessoa desfaz na conta nova não volta na próxima abertura.
        val sem = HistoricoEstavel.episodios(livro, nova, fNova, emptyMap())
        assertTrue(sem.novos.isEmpty())
    }

    @Test fun episodioDesfeitoNaOrigemSaiDoLivro() {
        val livro = Livro()
        val s = serie("A", "5", "A Série", 2021)
        val f = ficha(ep("11", 1, 1))
        HistoricoEstavel.episodios(livro, s, f, mapOf("A:e11" to Posicao(40 * min, 40 * min, 10L)))
        HistoricoEstavel.episodios(livro, s, f, emptyMap())   // "Não visto"
        assertTrue(livro.todas().isEmpty())
    }

    @Test fun continuarDeUmaSerieVistaSoNoTrakt() {
        val f = ficha(ep("1", 1, 1), ep("2", 1, 2), ep("3", 2, 1), ep("4", 2, 2))
        val vistos = setOf(1 to 1, 1 to 2, 2 to 1)
        val u = Series.ultimoVisto(f, { t, n -> (t to n) in vistos }, 99L)!!
        assertEquals("3", u.episodioId); assertEquals(2, u.temporada); assertEquals(1, u.numero); assertEquals(99L, u.quando)
        assertNull(Series.ultimoVisto(f, { _, _ -> false }, 99L))
        // Com o último visto, o botão da ficha oferece o seguinte (o visto some do "no meio").
        val s = Series.sugestao(f, "B", u, mapOf("B:e3" to Posicao(40 * min, 40 * min, 5L)))!!
        assertEquals("4", s.first.id)
    }

    @Test fun tiradaDoContinuarSoVoltaComEpisodioNovoNoTrakt() {
        val f = ficha(ep("1", 1, 1), ep("2", 1, 2), ep("3", 2, 1), ep("4", 2, 2))
        val vistos = setOf(1 to 1, 1 to 2, 2 to 1)
        val visto = { t: Int, n: Int -> (t to n) in vistos }
        // Tirou do Continuar quando o último era T2E1: o Trakt mostra o mesmo T2E1, não volta.
        assertNull(Series.ultimoVisto(f, visto, 9L, tirado = 2 to 1))
        // Tirou quando o último era T1E2 e o Trakt já mostra T2E1 (visto depois): volta.
        assertEquals("3", Series.ultimoVisto(f, visto, 9L, tirado = 1 to 2)!!.episodioId)
        // Depois de ver T2E2 no Trakt, volta também para quem tirou em T2E1.
        val mais = { t: Int, n: Int -> visto(t, n) || (t == 2 && n == 2) }
        assertEquals("4", Series.ultimoVisto(f, mais, 9L, tirado = 2 to 1)!!.episodioId)
        // Nunca tirou: como antes.
        assertEquals("3", Series.ultimoVisto(f, visto, 9L)!!.episodioId)
    }

    @Test fun tiradasVoltamDoJsonEFicamNoTeto() {
        val m = (1..250).associate { "A:s$it" to (it to it + 1) }
        val volta = Series.tiradasDeJson(Series.tiradasParaJson(m))
        assertEquals(200, volta.size)
        assertEquals(250 to 251, volta["A:s250"])
        assertTrue(Series.tiradasDeJson("lixo").isEmpty())
    }

    @Test fun jsonVoltaIgual() {
        val livro = Livro()
        HistoricoEstavel.filmes(livro, listOf(filme("A", "1", "Filme X", 2020, tmdb = 5)), mapOf("A:f1" to Posicao(50 * min, 100 * min, 3L)))
        HistoricoEstavel.series(livro, listOf(serie("A", "5", "Série Y", 2021)), mapOf("A:s5" to UltimoEpisodio("55", 2, 3, "Ep", "mkv", 7L)),
            mapOf("A:s5" to ProgressoSerie(3, 10, 100L, 0, 0, 2)))
        HistoricoEstavel.filmes(livro, listOf(filme("A", "1", "Filme X", 2020, tmdb = 5), filme("B", "2", "Filme X", 2020, tmdb = 5)), mapOf("A:f1" to Posicao(50 * min, 100 * min, 3L)))
        val antes = livro.lista()
        assertEquals(antes, HistoricoEstavel.deJson(HistoricoEstavel.paraJson(antes)))
        assertNull(Livro(HistoricoEstavel.deJson("não é json")).achar('f', "x", null, null))
    }

    @Test fun livroTemTeto() {
        val entradas = (1..HistoricoEstavel.MAX + 50).map {
            HistoricoEstavel.Entrada('f', "filme$it", null, null, "A", "A:f$it", it.toLong(), pos = Posicao(2 * min, 90 * min, it.toLong()))
        }
        val l = Livro(entradas).lista()
        assertEquals(HistoricoEstavel.MAX, l.size)
        assertEquals((HistoricoEstavel.MAX + 50).toLong(), l.first().quando)   // as mais novas ficam
    }
}
