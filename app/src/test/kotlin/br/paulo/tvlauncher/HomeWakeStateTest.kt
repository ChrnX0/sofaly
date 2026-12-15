package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A tela apagando/acendendo e o Voltar duplo moram em HomeWakeState (refatoração G, 04/12/2026): a MainActivity não
 * volta a declarar esses campos soltos. E o modo ambiente da cruz saiu com a espec do descanso (Paulo, 03/12/2026): a
 * HOME parada segue só a home que escurece + ilha, ou o descanso de tela do Android.
 */
class HomeWakeStateTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val estado get() = CodeSource.file("HomeWakeState.kt").readText()
    private val campos = listOf("engolirTecla", "vigiaTela", "ultimoVoltar", "apagouEm", "acendeuEm", "dormiuMs",
        "perguntouNestaVez", "splashPendenteAte")

    @Test fun aMainActivityNaoDeclaraOEstadoDaTela() {
        val soltos = campos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("campos da tela na MainActivity (vão em HomeWakeState): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val telaEstado = br.paulo.tvlauncher.home.HomeWakeState()"))
        for (c in campos) assertTrue("$c em HomeWakeState", Regex("""\bvar $c\b""").containsMatchIn(estado))
    }

    /** Comportamento real: instancia o estado e lê os valores iniciais (antes era regex no fonte). */
    @Test fun abrirOLauncherNaoEhLigarATv() {
        val e = br.paulo.tvlauncher.home.HomeWakeState()
        assertTrue("começa true: abrir o launcher não é \"ligar a TV\"", e.perguntouNestaVez)
        assertEquals("-1 = nenhuma tecla a engolir", -1, e.engolirTecla)
        assertEquals(0L, e.splashPendenteAte)
        assertEquals(0L, e.ultimoVoltar)
    }

    @Test fun oModoAmbienteDaCruzNaoVolta() {
        val ambiente = CodeSource.file("HomeAmbient.kt").readText()
        assertFalse(Regex("""\bvar ambiente\b""").containsMatchIn(home))
        for (f in listOf("entrarAmbiente", "sairAmbiente", "reagendarAmbiente"))
            assertFalse(f, Regex("""fun MainActivity\.$f\b""").containsMatchIn(ambiente))
        assertFalse(CodeSource.file("CruzOnda3.kt").readText().contains("fun entraAmbiente"))
    }
}
