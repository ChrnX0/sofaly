package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * As views do clima no topo moram em HomeWeatherViews e o que a linha do clima lembra em HomeWeatherState (refatoração G,
 * 07/12/2026): a MainActivity não volta a declará-los soltos.
 */
class HomeWeatherViewsTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val views = listOf("txtIcone", "imgIcone", "txtTemp", "txtChuva", "linhaChuva", "iconeChance", "txtChance",
        "txtMax", "txtMin", "iconeEclipse")
    private val estado = listOf("ultimoCodigo", "ultimoChovendo", "chuvaSoCurta", "ultimaChance", "ultimaTemp")

    @Test fun aMainActivityNaoDeclaraOClimaDoTopo() {
        val soltos = (views + estado).filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("clima do topo na MainActivity (vai em HomeWeatherViews/HomeWeatherState): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val climaViews = br.paulo.tvlauncher.home.HomeWeatherViews()"))
        val v = CodeSource.file("HomeWeatherViews.kt").readText()
        for (c in views) assertTrue("$c em HomeWeatherViews", Regex("""\blateinit var $c\b""").containsMatchIn(v))
        val e = CodeSource.file("HomeWeatherState.kt").readText()
        for (c in estado) assertTrue("$c em HomeWeatherState", Regex("""\bvar $c\b""").containsMatchIn(e))
        assertTrue(Regex("""var ultimoCodigo = -1\b""").containsMatchIn(e) && Regex("""var ultimaChance = -1\b""").containsMatchIn(e))
    }
}
