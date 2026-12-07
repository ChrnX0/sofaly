package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O estado da tela "Todos os apps" mora em AllAppsState (refatoração G, 04/12/2026): a MainActivity não volta a declarar
 * esses campos soltos, e os dados lidos fora da tela continuam @Volatile.
 */
class AllAppsStateTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val estado get() = CodeSource.file("AllAppsState.kt").readText()
    private val campos = listOf("escondidosLiberados", "pastaAberta", "filtroTodos", "dadosTodos")

    @Test fun aMainActivityNaoDeclaraOEstadoDeTodos() {
        val soltos = campos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("campos de Todos os apps na MainActivity (vão em AllAppsState): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val todosEstado = br.paulo.tvlauncher.home.AllAppsState()"))
        for (c in campos) assertTrue("$c em AllAppsState", Regex("""\bvar $c\b""").containsMatchIn(estado))
    }

    @Test fun osDadosContinuamVolateis() {
        assertTrue(Regex("""@Volatile var dadosTodos\b""").containsMatchIn(estado))
    }
}
