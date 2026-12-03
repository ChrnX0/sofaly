package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.IconeApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Caça r26 (03/12/2026), a HOME dividida em arquivos (HomeCovers, HomePills, HomeWeather): cinco defeitos antigos que
 * vieram junto na mudança de arquivo. A regra pura é testada direto; o ciclo de vida da Activity, pelo código.
 */
class HomeSplitGuardsTest {
    private fun src(nome: String) = CodeSource.file(nome).readText()

    /** O corpo de uma função/val, do cabeçalho até a próxima declaração no mesmo nível. */
    private fun trecho(texto: String, inicio: String, linhas: Int = 30): String {
        val i = texto.indexOf(inicio)
        assertTrue("não achei '$inicio'", i >= 0)
        return texto.substring(i).lineSequence().take(linhas).joinToString("\n")
    }

    // home_split-1: a arte de Filmes/Séries que chega depois do foco aparece no item em foco.
    @Test
    fun tipoDaCapaSegueOItemDaCruz() {
        assertEquals(IconeApp.Tipo.FILMES, tipoDaCapa("filmes"))
        assertEquals(IconeApp.Tipo.FILMES, tipoDaCapa("c:filme"))
        assertEquals(IconeApp.Tipo.FILMES, tipoDaCapa("cont:c:filme"))
        assertEquals(IconeApp.Tipo.SERIES, tipoDaCapa("series"))
        assertEquals(IconeApp.Tipo.SERIES, tipoDaCapa("cont:c:serie"))
        assertEquals(IconeApp.Tipo.TV, tipoDaCapa("c:tv"))
        assertEquals(IconeApp.Tipo.REDE, tipoDaCapa("rede"))
        assertEquals(IconeApp.Tipo.JOGOS, tipoDaCapa("central"))
        assertNull(tipoDaCapa("app:com.netflix.ninja"))
        assertNull(tipoDaCapa("c:jogo:com.exemplo"))
        assertNull(tipoDaCapa("radio"))
    }

    @Test
    fun arteProntaRedesenhaPeloItemDaCruzENaoPorTagDeView() {
        val capas = src("HomeCovers.kt")
        val arte = trecho(capas, "internal fun MainActivity.carregarArte(", 12)
        assertFalse("a tag de view não é posta por ninguém (a cruz é uma view só)", arte.contains("getTag("))
        assertTrue(arte.contains("cruz?.itemAtual()") && arte.contains("tipoDaCapa("))
        assertTrue("arteDoItem e a arte que chega depois usam a mesma regra",
            trecho(src("HomeMotion.kt"), "internal fun MainActivity.arteDoItem(").contains("tipoDaCapa("))
        val ids = File(CodeSource.repo, "app/src/main/res/values/ids.xml").readText()
        assertFalse("id morto", ids.contains("tag_capa_atalho"))
    }

    // home_split-2: a volta de 1 min do "Tocando agora" não sobrevive à HOME por trás nem ao onDestroy.
    @Test
    fun tarefaTocandoSoRodaComAHomeNaFrente() {
        val main = src("MainActivity.kt")
        val tarefa = trecho(main, "internal val tarefaTocando = Runnable {", 8)
        val guarda = tarefa.indexOf("if (isDestroyed || !homeNaFrente) return@Runnable")
        assertTrue("tarefaTocando sem guarda", guarda >= 0)
        assertTrue("a guarda vem antes do execute (fila fechada no onDestroy)", guarda < tarefa.indexOf("filaApps.execute"))
        val destroy = trecho(main, "override fun onDestroy()", 20)
        assertTrue(destroy.contains("ui.removeCallbacks(tarefaTocando)"))
        val pilula = trecho(src("HomePills.kt"), "internal fun MainActivity.mostrarTocando(", 40)
        val reArma = pilula.lineSequence().first { it.contains("postDelayed(tarefaTocando") }
        assertTrue("só re-arma com a HOME na frente: $reArma", reArma.contains("homeNaFrente"))
    }

    // home_split-3: resposta nula do clima libera a trava de 2 min, como a exceção.
    @Test
    fun climaSemRespostaLiberaATrava() {
        val busca = trecho(src("HomeWeather.kt"), "internal fun MainActivity.buscarClima()", 12)
        val linha = busca.lineSequence().first { it.contains("ClimaFontes.buscar(this)") }
        assertTrue("null precisa zerar ultimaBuscaClimaMs: $linha", linha.contains("ultimaBuscaClimaMs = 0L"))
    }

    // home_split-4: trocar o lugar do clima busca na hora, sem a espera dos 5 min nem a trava de 2 min.
    @Test
    fun lugarNovoForcaABusca() {
        val main = src("MainActivity.kt")
        val ouvinte = trecho(main, "private val ouvinteLocal =", 3)
        assertTrue(ouvinte.contains("buscaPorLugar") && !ouvinte.contains("tarefaClima"))
        val busca = trecho(main, "private val buscaPorLugar = Runnable", 1)
        assertTrue(busca.contains("ultimaBuscaClimaMs = 0L") && busca.contains("buscarClima()"))
        assertTrue("onPause solta a busca pendente", trecho(main, "override fun onPause()", 40).contains("ui.removeCallbacks(buscaPorLugar)"))
    }

    // home_split-7: lista de canais ausente não fixa um guiaId vazio para a vida da Activity.
    @Test
    fun guiaIdSoFicaGuardadoQuandoAListaRespondeu() {
        val prog = trecho(src("HomeCovers.kt"), "internal fun MainActivity.programasDeAgora(", 20)
        val atribui = prog.lineSequence().filter { it.contains("guiaIdAchado = ") }.toList()
        assertEquals(1, atribui.size)
        assertTrue(atribui.single(), atribui.single().contains("if (!canais.isNullOrEmpty())"))
    }
}
