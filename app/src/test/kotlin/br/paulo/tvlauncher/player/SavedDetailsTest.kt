package br.paulo.tvlauncher.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** O que a ficha faz com cada resposta do servidor quando a cópia guardada já está na tela (23/12/2026). */
class SavedDetailsTest {
    private val copia = FichaFilme(sinopse = "guardada")
    private val nova = FichaFilme(sinopse = "nova")

    @Test fun respostaNovaTrocaACopia() =
        assertEquals(SavedDetails.Step(nova, failed = false, redraw = true), SavedDetails.answer(copia, nova))

    @Test fun respostaIgualNaoRedesenha() =
        assertEquals(SavedDetails.Step(copia, failed = false, redraw = false), SavedDetails.answer(copia, copia.copy()))

    @Test fun semRespostaACopiaFicaEATelaDiz() =
        assertEquals(SavedDetails.Step(copia, failed = true, redraw = true), SavedDetails.answer(copia, null))

    @Test fun semCopia() {
        assertEquals(SavedDetails.Step(nova, failed = false, redraw = true), SavedDetails.answer(null, nova))
        assertEquals(SavedDetails.Step(null, failed = true, redraw = true), SavedDetails.answer<FichaFilme>(null, null))
    }
}
