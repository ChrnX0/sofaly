package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O estado de "sem internet" da HOME mora em HomeOfflineState (refatoração G, 04/12/2026): a MainActivity não volta a
 * declarar esses campos soltos (as views da pílula continuam nela).
 */
class HomeOfflineStateTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val estado get() = CodeSource.file("HomeOfflineState.kt").readText()
    private val campos = listOf("vigiaRede", "semInternetDesde", "semInternetCruz")

    @Test fun aMainActivityNaoDeclaraOEstadoSemInternet() {
        val soltos = campos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("campos de sem internet na MainActivity (vão em HomeOfflineState): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val semRede = br.paulo.tvlauncher.home.HomeOfflineState()"))
        for (c in campos) assertTrue("$c em HomeOfflineState", Regex("""\bvar $c\b""").containsMatchIn(estado))
    }
}
