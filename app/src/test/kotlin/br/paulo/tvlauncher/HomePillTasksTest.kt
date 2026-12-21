package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As tarefas e ouvintes das pílulas do topo (timer, despertador e Tocando agora) moram em HomePillTasks (refatoração G, 08/12/2026). */
class HomePillTasksTest {
    private val main get() = CodeSource.file("MainActivity.kt").readText()
    // O par liga/solta do onResume/onPause mora em HomeForegroundTasks (08/12/2026): o ciclo de vida é a soma dos dois.
    // O corpo do onDestroy mora em HomeStopDestroy (08/12/2026).
    private val home get() = main + "\n" + CodeSource.file("HomeForegroundTasks.kt").readText() + "\n" + CodeSource.file("HomeStopDestroy.kt").readText()
    private val antigos = listOf("tarefaTimer", "vigiaTocando", "tarefaTocando", "ouvinteAlarmes", "ouvinteTimer")

    @Test fun aMainActivityNaoDeclaraAsTarefasDasPilulas() {
        val soltas = antigos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(main) }
        assertEquals("na MainActivity (vão em HomePillTasks): $soltas", emptyList<String>(), soltas)
        assertTrue(main.contains("internal val tarefasPilulas = br.paulo.tvlauncher.home.HomePillTasks(this)"))
    }

    /** onResume liga, onPause solta e onDestroy larga as mesmas tarefas de antes; o vigia segue o mesmo ciclo. */
    @Test fun oCicloDeVidaLigaESoltaAsMesmas() {
        assertTrue(home.contains("ui.post(tarefasPilulas.timer)"))
        assertTrue(home.contains("ui.removeCallbacks(tarefasPilulas.timer)"))
        assertEquals("onPause e onDestroy soltam o Tocando agora", 2, Regex("""ui\.removeCallbacks\(tarefasPilulas\.tocando\)""").findAll(home).count())
        for (m in listOf("ligar", "desligar", "soltar")) assertTrue("vigia.$m", home.contains("tarefasPilulas.vigiaTocando.$m()"))
        // Os ouvintes do despertador e do timer (mudança de fora) entram no onResume e saem no onPause.
        for (o in listOf("ouvinteAlarmes", "ouvinteTimer")) {
            assertTrue("registra $o", home.contains(".registerOnSharedPreferenceChangeListener(tarefasPilulas.$o)"))
            assertTrue("solta $o", home.contains(".unregisterOnSharedPreferenceChangeListener(tarefasPilulas.$o)"))
        }
        val tarefas = CodeSource.file("HomePillTasks.kt").readText()
        assertTrue("o ouvinte do timer re-arma a mesma tarefa", tarefas.contains("a.ui.post { a.ui.removeCallbacks(timer); a.ui.post(timer) }"))
    }
}
