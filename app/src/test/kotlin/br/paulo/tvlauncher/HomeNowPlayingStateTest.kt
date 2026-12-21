package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A pílula "Tocando agora" (views e o que ela mostra) mora em HomeNowPlayingState (refatoração G, 07/12/2026): a
 * MainActivity não volta a declarar esses campos soltos.
 */
class HomeNowPlayingStateTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val estado get() = CodeSource.file("HomeNowPlayingState.kt").readText()
    private val antigos = listOf("capsulaTocando", "pilulaTocando", "capaTocando", "barrasTocando", "txtTocandoTitulo",
        "txtTocandoSub", "pacoteTocando", "tocandoNosso", "tipoNosso", "capaTocandoDe", "ouvindoCruz", "capsulaPronta")
    private val novos = listOf("capsula", "pilula", "capa", "barras", "titulo", "sub", "pacote", "nosso", "tipoNosso",
        "capaDe", "ouvindoCruz", "pronta")

    @Test fun aMainActivityNaoDeclaraATocandoAgora() {
        val soltos = antigos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("campos do Tocando agora na MainActivity (vão em HomeNowPlayingState): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val tocando = br.paulo.tvlauncher.home.HomeNowPlayingState()"))
        for (c in novos) assertTrue("$c em HomeNowPlayingState", Regex("""\b(?:var|val) $c\b""").containsMatchIn(estado))
    }
}
