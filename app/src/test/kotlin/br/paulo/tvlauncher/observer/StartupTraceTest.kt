package br.paulo.tvlauncher.observer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Abertura a frio em etapas (EXTRAS abertura): cada etapa com o instante e quanto levou desde a anterior. */
class StartupTraceTest {
    @Test fun etapasComDiferenca() {
        val t = StartupTrace.texto(listOf("app_onCreate" to 180L, "app_pronto" to 260L, "home_1o_quadro" to 900L), completa = true)
        val linhas = t.lines()
        assertEquals(3, linhas.size)
        assertTrue(linhas[0], linhas[0].contains("180 ms") && linhas[0].contains("(+180)"))
        assertTrue(linhas[1], linhas[1].contains("260 ms") && linhas[1].contains("(+80)"))
        assertTrue(linhas[2], linhas[2].contains("900 ms") && linhas[2].contains("(+640)"))
    }

    @Test fun semQuadroAvisa() {
        assertTrue(StartupTrace.texto(listOf("app_onCreate" to 10L), completa = false).startsWith("abertura ainda sem"))
        assertTrue(StartupTrace.texto(emptyList(), completa = false).startsWith("sem etapas"))
    }
}
