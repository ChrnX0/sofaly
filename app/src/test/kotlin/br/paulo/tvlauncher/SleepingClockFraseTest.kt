package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * A troca de frase do relógio do descanso lê a lista 700 ms depois (no fim do fade). Se `atualizar` esvaziar a lista
 * nesse intervalo, `frases[iFrase]` estouraria; por isso toda leitura dentro do fade usa getOrNull.
 */
class SleepingClockFraseTest {
    @Test
    fun fimDoFadeNaoIndexaAListaDiretamente() {
        val fonte = CodeSource.file("SleepingClock.kt").readText()
        val fade = fonte.lines().first { it.contains("withEndAction") && it.contains("frases") }
        assertFalse("o fim do fade não pode usar frases[iFrase]", fade.contains("frases[iFrase]"))
    }
}
