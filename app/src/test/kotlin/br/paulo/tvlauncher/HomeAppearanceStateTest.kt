package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Com o que a HOME foi montada e a prévia ao vivo moram em HomeAppearanceState (refatoração G, 04/12/2026): a
 * MainActivity não volta a declarar esses campos soltos.
 */
class HomeAppearanceStateTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val estado get() = CodeSource.file("HomeAppearanceState.kt").readText()
    private val campos = listOf("assinaturaFundo", "idiomaMontado", "assinaturaLayout", "previaLigada", "congelada")

    @Test fun aMainActivityNaoDeclaraAAparenciaMontada() {
        val soltos = campos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("campos da aparência na MainActivity (vão em HomeAppearanceState): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val aparencia = br.paulo.tvlauncher.home.HomeAppearanceState()"))
        for (c in campos) assertTrue("$c em HomeAppearanceState", Regex("""\bvar $c\b""").containsMatchIn(estado))
    }
}
