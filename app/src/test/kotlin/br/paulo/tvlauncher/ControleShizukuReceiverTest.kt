package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Auditoria 10/11/2026 (privilegios-3): pelo receiver dos apps (API_V23) só passam INICIAR, PARAR e ESTADO. */
class ControleShizukuReceiverTest {
    private val soAdb = listOf(
        ControleShizukuReceiver.OCULTAR, ControleShizukuReceiver.REINICIAR, ControleShizukuReceiver.TESTE_ERRO,
        ControleShizukuReceiver.ROTINA, ControleShizukuReceiver.ROTULOS, ControleShizukuReceiver.ERROS,
        ControleShizukuReceiver.DEBLOAT, ControleShizukuReceiver.PAINEL_PIN, ControleShizukuReceiver.EXTRAS,
        ControleShizukuReceiver.RECADO, "br.paulo.tvlauncher.QUALQUER_OUTRA")

    @Test fun appsSoLigamDesligamEPerguntam() {
        for (a in AcoesControle.DOS_APPS) { assertTrue(a, AcoesControle.permitida(a, viaAdb = false)) }
        for (a in soAdb) assertFalse(a, AcoesControle.permitida(a, viaAdb = false))
        assertFalse(AcoesControle.permitida(null, viaAdb = false))
    }

    @Test fun adbPodeTudo() {
        for (a in soAdb + AcoesControle.DOS_APPS) assertTrue(a, AcoesControle.permitida(a, viaAdb = true))
    }

    @Test fun rotulosFalhaNaoViraJsonVazio() {
        var avisou: Throwable? = null
        val ok = AcoesControle.rotulosJson({ mapOf("a.b" to "App") }) { avisou = it }
        assertEquals("""{"a.b":"App"}""", ok)
        val falha = AcoesControle.rotulosJson({ throw IllegalStateException("pm morto") }) { avisou = it }
        assertEquals("erro em ROTULOS: IllegalStateException", falha)
        assertTrue("a falha tem de ser avisada", avisou is IllegalStateException)
        // O texto da exceção (pode ter dado do aparelho) não vai na resposta.
        assertFalse(falha.contains("pm morto"))
    }

    @Test fun esperaParaAssimQueFicaPronto() {
        var t = 0L; var pausas = 0
        val r = AcoesControle.esperar(3_000, 50, { t }, { t += it; pausas++ }) { t >= 150 }
        assertTrue(r); assertEquals(3, pausas)   // 0, 50, 100 -> pronto em 150: nada de esperar os 3 s
    }

    @Test fun esperaEstouraSemFicarPronto() {
        var t = 0L
        val r = AcoesControle.esperar(300, 100, { t }, { t += it }) { false }
        assertFalse(r); assertEquals(300L, t)
    }

    @Test fun esperaJaProntoNaoDorme() {
        var pausas = 0
        assertTrue(AcoesControle.esperar(3_000, 50, { 0L }, { pausas++ }) { true }); assertEquals(0, pausas)
    }
}
