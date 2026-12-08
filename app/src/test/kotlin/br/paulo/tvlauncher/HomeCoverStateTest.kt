package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As capas, a arte do último filme/série e as fichas moram em HomeCoverState (refatoração G, 07/12/2026). */
class HomeCoverStateTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val estado get() = CodeSource.file("HomeCoverState.kt").readText()
    private val antigos = listOf("capas", "capasRecentes", "capasPorUso", "arteAtalho", "fichaFilme", "fichaSerie", "posicoesHome", "capaPedida")

    @Test fun aMainActivityNaoDeclaraAsCapas() {
        val soltos = antigos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("capas na MainActivity (vão em HomeCoverState): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val capasDaHome = br.paulo.tvlauncher.home.HomeCoverState()"))
    }

    /** O que a fila dos apps grava fora da tela continua @Volatile, e os mapas continuam seguros entre threads. */
    @Test fun foraDaTelaContinuaSeguro() {
        for (c in listOf("porUso", "fichaFilme", "fichaSerie", "posicoes")) assertTrue("$c @Volatile", Regex("""@Volatile var $c\b""").containsMatchIn(estado))
        for (c in listOf("porPacote", "arteAtalho")) assertTrue("$c ConcurrentHashMap", Regex("""val $c = java\.util\.concurrent\.ConcurrentHashMap""").containsMatchIn(estado))
    }
}
