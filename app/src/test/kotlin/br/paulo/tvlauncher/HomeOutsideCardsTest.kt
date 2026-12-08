package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cartões dos apps, vitrine, widgets e cartões dos plugins moram em HomeOutsideCards (refatoração G, 08/12/2026). */
class HomeOutsideCardsTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val estado get() = CodeSource.file("HomeOutsideCards.kt").readText()
    private val antigos = listOf("cartoesApps", "vitrine", "camadaWidgets", "cartoesPlugin", "imagensPlugin")

    @Test fun aMainActivityNaoDeclaraOQueVemDeFora() {
        val soltos = antigos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("na MainActivity (vão em HomeOutsideCards): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val deFora = br.paulo.tvlauncher.home.HomeOutsideCards()"))
    }

    /** O que a fila dos apps grava fora da tela continua @Volatile. */
    @Test fun foraDaTelaContinuaVolatile() {
        for (c in listOf("apps", "plugins", "imagensPlugin")) assertTrue("$c @Volatile", Regex("""@Volatile var $c\b""").containsMatchIn(estado))
    }
}
