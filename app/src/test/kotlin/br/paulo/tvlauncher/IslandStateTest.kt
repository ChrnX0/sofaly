package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O estado da Ilha mora em IslandState (refatoração G, 04/12/2026): a MainActivity não volta a declarar campos `ilha*`
 * soltos, e os que são lidos fora da thread da tela continuam @Volatile.
 */
class IslandStateTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val estado get() = CodeSource.file("IslandState.kt").readText()

    @Test fun aMainActivityNaoDeclaraCamposDaIlha() {
        val soltos = Regex("""\b(?:var|val)\s+(ilha[A-Z]\w*)""").findAll(home).map { it.groupValues[1] }.toList()
        assertEquals("campos da Ilha na MainActivity (vão em IslandState): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val ilha = IslandState()"))
    }

    @Test fun osLidosForaDaTelaContinuamVolateis() {
        for (c in listOf("lembrete", "agenda", "uv", "ceu", "sofy", "recado", "resumo", "sofyManha", "indicadores"))
            assertTrue("$c @Volatile", Regex("""@Volatile var $c\b""").containsMatchIn(estado))
    }
}
