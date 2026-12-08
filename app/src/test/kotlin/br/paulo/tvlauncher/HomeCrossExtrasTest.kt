package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gravando, jogo do time, guia e último jogo da cruz moram em HomeCrossExtras (refatoração G, 08/12/2026). */
class HomeCrossExtrasTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val estado get() = CodeSource.file("HomeCrossExtras.kt").readText()
    private val antigos = listOf("gravandoTv", "jogoCruz", "guiaPedidoEm", "guiaIdAchado", "ultimoJogo")

    @Test fun aMainActivityNaoDeclaraOsExtrasDaCruz() {
        val soltos = antigos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("na MainActivity (vão em HomeCrossExtras): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val extrasCruz = br.paulo.tvlauncher.home.HomeCrossExtras()"))
    }

    /** Tudo é gravado fora da thread da tela (fila dos apps ou placar): continua @Volatile. */
    @Test fun foraDaTelaContinuaVolatile() {
        for (c in listOf("gravando", "jogo", "guiaPedidoEm", "guiaIdAchado", "ultimoJogo"))
            assertTrue("$c @Volatile", Regex("""@Volatile var $c\b""").containsMatchIn(estado))
    }
}
