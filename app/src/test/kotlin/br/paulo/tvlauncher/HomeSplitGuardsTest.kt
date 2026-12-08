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
        val tarefa = trecho(src("HomePillTasks.kt"), "val tocando = Runnable {", 8)
        val guarda = tarefa.indexOf("if (a.isDestroyed || !a.homeNaFrente) return@Runnable")
        assertTrue("tarefa do Tocando agora sem guarda", guarda >= 0)
        assertTrue("a guarda vem antes do execute (fila fechada no onDestroy)", guarda < tarefa.indexOf("a.filaApps.execute"))
        val destroy = trecho(src("HomeStopDestroy.kt"), "internal fun MainActivity.desmontar()", 20)   // o corpo do onDestroy (08/12/2026)
        assertTrue(destroy.contains("ui.removeCallbacks(tarefasPilulas.tocando)"))
        val pilula = trecho(src("HomePills.kt"), "internal fun MainActivity.mostrarTocando(", 40)
        val reArma = pilula.lineSequence().first { it.contains("postDelayed(tarefasPilulas.tocando") }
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
        val tarefas = src("HomeWeatherTasks.kt")
        val ouvinte = trecho(tarefas, "val ouvinteLocal =", 3)
        assertTrue(ouvinte.contains("buscaPorLugar") && !Regex("""\bclima\b""").containsMatchIn(ouvinte))
        val busca = trecho(tarefas, "val buscaPorLugar = Runnable", 1)
        assertTrue(busca.contains("ultimaBuscaClimaMs = 0L") && busca.contains("buscarClima()"))
        assertTrue("onPause solta a busca pendente", trecho(src("HomeResumePause.kt"), "internal fun MainActivity.sairDaFrente()", 40).contains("soltarPilulasEClima()") &&
            trecho(src("HomeForegroundTasks.kt"), "internal fun MainActivity.soltarPilulasEClima()", 12).contains("ui.removeCallbacks(tarefasClima.buscaPorLugar)"))
    }

    // Caça r29 (home-weather-lugar-pausada): o lugar trocado com a HOME pausada (Configurações, painel com um app na frente)
    // não chega ao ouvinteLocal; na volta, o ciclo do clima (HomeWeatherTasks.clima) compara a hora da troca com a do clima salvo e busca já.
    @Test
    fun lugarTrocadoComAHomePausadaBuscaNaVolta() {
        // A regra: clima salvo antes da troca é de outra cidade; depois da troca (ou sem troca nenhuma), não.
        assertTrue(br.paulo.tvlauncher.weather.LocalClima.climaDeAntes(alteradoEm = 2_000L, salvoEm = 1_000L))
        assertFalse(br.paulo.tvlauncher.weather.LocalClima.climaDeAntes(alteradoEm = 1_000L, salvoEm = 2_000L))
        assertFalse(br.paulo.tvlauncher.weather.LocalClima.climaDeAntes(alteradoEm = 0L, salvoEm = 0L))
        val local = src("LocalClima.kt")
        assertTrue("gravar marca a hora da troca", trecho(local, "fun gravar(", 6).contains("CHAVE_ALTERADO"))
        assertTrue("limpar marca a hora da troca", trecho(local, "fun limpar(", 5).contains("CHAVE_ALTERADO"))
        val tarefa = trecho(src("HomeWeatherTasks.kt"), "val clima = object : Runnable", 18)
        assertTrue("o ciclo do clima olha a troca de lugar", tarefa.contains("LocalClima.climaDeAntes(LocalClima.alteradoEm("))
        val espera = tarefa.lineSequence().first { it.contains("ui.postDelayed(this, ciclo - idade)") }
        assertTrue("lugar novo não espera o ciclo: $espera", espera.contains("!lugarNovo"))
        assertTrue("lugar novo passa pela trava de 2 min", tarefa.contains("if (lugarNovo) a.ultimaBuscaClimaMs = 0L"))
    }

    // home_split-7: lista de canais ausente não fixa um guiaId vazio para a vida da Activity.
    @Test
    fun guiaIdSoFicaGuardadoQuandoAListaRespondeu() {
        val prog = trecho(src("HomeContinueLoad.kt"), "internal fun MainActivity.programasDeAgora(", 20)
        val atribui = prog.lineSequence().filter { it.contains("guiaIdAchado = ") }.toList()
        assertEquals(1, atribui.size)
        assertTrue(atribui.single(), atribui.single().contains("if (!canais.isNullOrEmpty())"))
    }
}
