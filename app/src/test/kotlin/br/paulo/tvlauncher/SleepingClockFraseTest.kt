package br.paulo.tvlauncher

import br.paulo.tvlauncher.screensaver.FraseDoRelogio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A troca de frase do relógio do descanso lê a lista 700 ms depois (no fim do fade). Se `atualizar` esvaziar a lista
 * nesse intervalo, indexar direto estouraria. O comportamento está em [FraseDoRelogio.em]; o teste de fonte antigo
 * só procurava o texto `frases[iFrase]` e passaria com qualquer outra forma de estourar.
 */
class SleepingClockFraseTest {
    @Test fun listaEsvaziadaNoFadeDaTextoVazio() {
        assertEquals("", FraseDoRelogio.em(emptyList(), 1))
    }

    @Test fun posicaoQueSumiuDaTextoVazio() {
        assertEquals("", FraseDoRelogio.em(listOf("a"), 3))
    }

    @Test fun posicaoValidaDevolveAFrase() {
        assertEquals("b", FraseDoRelogio.em(listOf("a", "b"), 1))
    }

    @Test fun oFimDoFadeUsaAFuncaoPura() {   // guarda: a linha do fade não volta a indexar direto
        val fade = CodeSource.file("SleepingClock.kt").readText().lines().first { it.contains("withEndAction") && it.contains("frases") }
        assertTrue(fade.contains("FraseDoRelogio.em("))
    }
}
