package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Os ícones da cruz já feitos moram em HomeCrossIconCache (refatoração G, 07/12/2026): a MainActivity não volta a declará-los soltos. */
class HomeCrossIconCacheTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val cache get() = CodeSource.file("HomeCrossIconCache.kt").readText()
    private val antigos = listOf("estiloCruz", "iconesCruz", "iconesAppCruz", "iconesTrocados", "estiloAppCruz", "iconeCruzApp")

    @Test fun aMainActivityNaoDeclaraOsIconesDaCruz() {
        val soltos = antigos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("ícones da cruz na MainActivity (vão em HomeCrossIconCache): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val iconesDaCruz = br.paulo.tvlauncher.home.HomeCrossIconCache(this)"))
        for (c in listOf("estilo", "porLugar", "porApp", "trocados", "estiloApp", "bitmapApp"))
            assertTrue("$c em HomeCrossIconCache", Regex("""\bval $c\b""").containsMatchIn(cache))
    }

    /** Os conjuntos de Aparência continuam lidos uma vez, só quando a cruz pede o 1º ícone (como os lazy da MainActivity). */
    @Test fun conjuntosLidosSoNaPrimeiraVez() {
        for (c in listOf("estilo", "trocados", "estiloApp")) assertTrue("$c by lazy", Regex("""val $c by lazy""").containsMatchIn(cache))
    }
}
