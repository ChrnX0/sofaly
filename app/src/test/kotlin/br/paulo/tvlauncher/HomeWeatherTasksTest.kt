package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As tarefas do clima (ouvinte do lugar, busca por lugar, ciclo do clima, eclipse) moram em HomeWeatherTasks (refatoração G, 08/12/2026). */
class HomeWeatherTasksTest {
    private val main get() = CodeSource.file("MainActivity.kt").readText()
    // O par liga/solta do onResume/onPause mora em HomeForegroundTasks (08/12/2026): o ciclo de vida é a soma dos dois.
    private val home get() = main + "\n" + CodeSource.file("HomeForegroundTasks.kt").readText()
    private val antigos = listOf("ouvinteLocal", "buscaPorLugar", "tarefaClima", "tarefaEclipse")

    @Test fun aMainActivityNaoDeclaraAsTarefasDoClima() {
        val soltas = antigos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(main) }
        assertEquals("na MainActivity (vão em HomeWeatherTasks): $soltas", emptyList<String>(), soltas)
        assertTrue(main.contains("internal val tarefasClima = br.paulo.tvlauncher.home.HomeWeatherTasks(this)"))
    }

    /** onResume liga e onPause solta as mesmas tarefas de antes, e o ouvinte do lugar entra e sai junto. */
    @Test fun oCicloDeVidaLigaESoltaAsMesmas() {
        for (t in listOf("clima", "eclipse")) {
            assertTrue("liga $t", home.contains("ui.post(tarefasClima.$t)"))
            assertTrue("solta $t", home.contains("ui.removeCallbacks(tarefasClima.$t)"))
        }
        assertTrue(home.contains("registerOnSharedPreferenceChangeListener(tarefasClima.ouvinteLocal)"))
        assertTrue(home.contains("unregisterOnSharedPreferenceChangeListener(tarefasClima.ouvinteLocal)"))
    }
}
