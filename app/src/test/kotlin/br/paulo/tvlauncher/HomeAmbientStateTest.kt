package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O estado do modo ambiente e da tela apagando/acendendo mora em HomeAmbientState (refatoração G, 04/12/2026): a
 * MainActivity não volta a declarar esses campos soltos, e "Quem está vendo?" continua começando como já perguntado.
 */
class HomeAmbientStateTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val estado get() = CodeSource.file("HomeAmbientState.kt").readText()
    private val campos = listOf("relogioAmbiente", "engolirTecla", "vigiaTela", "ultimoVoltar", "apagouEm", "acendeuEm",
        "dormiuMs", "perguntouNestaVez", "splashPendenteAte")

    @Test fun aMainActivityNaoDeclaraOEstadoDoAmbiente() {
        val soltos = campos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("campos do ambiente na MainActivity (vão em HomeAmbientState): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val ambienteEstado = br.paulo.tvlauncher.home.HomeAmbientState()"))
        for (c in campos) assertTrue("$c em HomeAmbientState", Regex("""\bvar $c\b""").containsMatchIn(estado))
    }

    @Test fun abrirOLauncherNaoEhLigarATv() {
        assertTrue(Regex("""var perguntouNestaVez = true\b""").containsMatchIn(estado))
        assertTrue(Regex("""var engolirTecla = -1\b""").containsMatchIn(estado))
    }
}
