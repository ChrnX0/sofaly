package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As tarefas da Ilha (encolher, rodízio, tique, progresso, acordou) moram em HomeIslandTasks (refatoração G, 08/12/2026). */
class HomeIslandTasksTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val tarefas get() = CodeSource.file("HomeIslandTasks.kt").readText()
    private val antigos = listOf("tarefaIlhaEncolhe", "tarefaIlhaGira", "tarefaIlhaTique", "tarefaIlhaAcordou", "tarefaProgresso", "diaDasPilulas")

    @Test fun aMainActivityNaoDeclaraAsTarefasDaIlha() {
        val soltas = antigos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("na MainActivity (vão em HomeIslandTasks): $soltas", emptyList<String>(), soltas)
        assertTrue(home.contains("internal val tarefasIlha = br.paulo.tvlauncher.home.HomeIslandTasks(this)"))
    }

    @Test fun asCincoTarefasExistem() {
        for (t in listOf("encolhe", "gira", "progresso", "tique", "acordou"))
            assertTrue("$t em HomeIslandTasks", Regex("""\bval $t\b""").containsMatchIn(tarefas))
    }
}
