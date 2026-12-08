package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As tarefas das pílulas do topo (timer e Tocando agora) moram em HomePillTasks (refatoração G, 08/12/2026). */
class HomePillTasksTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val antigos = listOf("tarefaTimer", "vigiaTocando", "tarefaTocando")

    @Test fun aMainActivityNaoDeclaraAsTarefasDasPilulas() {
        val soltas = antigos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("na MainActivity (vão em HomePillTasks): $soltas", emptyList<String>(), soltas)
        assertTrue(home.contains("internal val tarefasPilulas = br.paulo.tvlauncher.home.HomePillTasks(this)"))
    }

    /** onResume liga, onPause solta e onDestroy larga as mesmas tarefas de antes; o vigia segue o mesmo ciclo. */
    @Test fun oCicloDeVidaLigaESoltaAsMesmas() {
        assertTrue(home.contains("ui.post(tarefasPilulas.timer)"))
        assertTrue(home.contains("ui.removeCallbacks(tarefasPilulas.timer)"))
        assertEquals("onPause e onDestroy soltam o Tocando agora", 2, Regex("""ui\.removeCallbacks\(tarefasPilulas\.tocando\)""").findAll(home).count())
        for (m in listOf("ligar", "desligar", "soltar")) assertTrue("vigia.$m", home.contains("tarefasPilulas.vigiaTocando.$m()"))
        // O vigia do timer (prefs de fora) re-arma a mesma tarefa.
        assertTrue(home.contains("ui.removeCallbacks(tarefasPilulas.timer); ui.post(tarefasPilulas.timer)"))
    }
}
