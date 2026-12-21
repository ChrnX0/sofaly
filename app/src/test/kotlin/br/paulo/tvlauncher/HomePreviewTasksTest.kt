package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As tarefas e ouvintes da prévia ao vivo moram em HomePreviewTasks (refatoração G, 08/12/2026). */
class HomePreviewTasksTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val previa get() = CodeSource.file("HomePreview.kt").readText()
    private val antigos = listOf("PREFS_PREVIA", "tarefaPrevia", "ouvintePrevia", "congelar", "refazerAjuste", "ouvinteAjuste")

    @Test fun aMainActivityNaoDeclaraAsTarefasDaPrevia() {
        val soltas = antigos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("na MainActivity (vão em HomePreviewTasks): $soltas", emptyList<String>(), soltas)
        assertTrue(home.contains("internal val tarefasPrevia = br.paulo.tvlauncher.home.HomePreviewTasks(this)"))
    }

    /** Ligar e desligar a prévia mexem nos mesmos ouvintes e tarefas; o Ajuste fino entra no onCreate e sai no onDestroy. */
    @Test fun ligarEDesligarUsamAsMesmas() {
        assertEquals(2, Regex("""for \(n in tarefasPrevia\.prefs\)""").findAll(previa).count())
        assertTrue(previa.contains("registerOnSharedPreferenceChangeListener(tarefasPrevia.ouvinte)"))
        assertTrue(previa.contains("unregisterOnSharedPreferenceChangeListener(tarefasPrevia.ouvinte)"))
        assertTrue(previa.contains("ui.postDelayed(tarefasPrevia.congelar, HomeConstants.CONGELAR_APOS_MS)"))
        assertTrue(previa.contains("ui.removeCallbacks(tarefasPrevia.congelar)"))
        assertTrue(previa.contains("ui.removeCallbacks(tarefasPrevia.tarefa)"))
        assertTrue(CodeSource.file("HomeCreate.kt").readText().contains("Extras.ouvir(this, tarefasPrevia.ouvinteAjuste)"))   // corpo do onCreate
        assertTrue(CodeSource.file("HomeStopDestroy.kt").readText().contains("Extras.parar(this, tarefasPrevia.ouvinteAjuste)"))   // corpo do onDestroy
    }
}
