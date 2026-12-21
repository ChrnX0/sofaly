package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O clima da tela mora em HomeWeatherState (refatoração G, 04/12/2026): a MainActivity não volta a declarar esses
 * campos soltos, e o ponto (lido fora da thread da tela) continua @Volatile.
 */
class HomeWeatherStateTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val estado get() = CodeSource.file("HomeWeatherState.kt").readText()
    private val campos = listOf("pontoAtual", "ultimoChuvaAgora", "iconeClima", "ceuCoberto", "eclipseAgora", "ultimoEDia")

    @Test fun aMainActivityNaoDeclaraOClima() {
        val soltos = campos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("campos do clima na MainActivity (vão em HomeWeatherState): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val climaEstado = br.paulo.tvlauncher.home.HomeWeatherState()"))
        for (c in campos) assertTrue("$c em HomeWeatherState", Regex("""\bvar $c\b""").containsMatchIn(estado))
    }

    @Test fun oPontoContinuaVolatil() {
        assertTrue(Regex("""@Volatile var pontoAtual\b""").containsMatchIn(estado))
    }
}
