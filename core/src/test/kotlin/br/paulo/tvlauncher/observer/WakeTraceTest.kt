package br.paulo.tvlauncher.observer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O que pesa na thread da tela ao acordar a TV (EXTRAS acordar): a janela que soma e separa as mensagens lentas. */
class WakeTraceTest {
    @Test fun janelaSomaOcupacaoESoGuardaAsLentas() {
        val j = WakeTrace.Janela(lentaMs = 30, janelaMs = 1_000)
        assertFalse(j.mensagem({ "curta" }, 0, 5))
        assertFalse(j.mensagem({ "onResume" }, 10, 120))
        assertFalse(j.mensagem({ "quadro" }, 200, 30))
        assertEquals(3, j.mensagens)
        assertEquals(155L, j.ocupada)
        assertEquals(listOf("onResume", "quadro"), j.lentas.map { it.first })
    }

    @Test fun nomeSoEMontadoParaAsLentas() {
        val j = WakeTrace.Janela(lentaMs = 30, janelaMs = 1_000)
        j.mensagem({ throw AssertionError("não devia montar o nome de mensagem curta") }, 0, 2)
    }

    @Test fun fechaQuandoUmaMensagemPassaDaJanela() {
        val j = WakeTrace.Janela(lentaMs = 30, janelaMs = 1_000)
        assertTrue(j.mensagem({ "longa" }, 900, 200))   // começou dentro: conta e fecha
        assertEquals(1, j.lentas.size)
        assertTrue(j.mensagem({ "fora" }, 1_500, 50))   // começou fora: não conta
        assertEquals(1, j.mensagens)
    }

    @Test fun textoEmOrdemDeTempoComQuadro() {
        val a = WakeTrace.Acordar(listOf(Triple("b", 300L, 40L), Triple("a", 20L, 200L)), 400, 12, 230)
        val t = WakeTrace.texto(a)
        assertTrue(t, t.lines()[0].contains("230 ms") && t.lines()[0].contains("400 ms em 12"))
        assertTrue(t, t.lines()[1].startsWith("a ") && t.lines()[2].startsWith("b "))
        assertTrue(WakeTrace.texto(WakeTrace.Acordar(emptyList(), 3, 1, null)).contains("fora da janela"))
        assertTrue(WakeTrace.resumo(a).contains("a 200ms@20"))
    }

    @Test fun marcasSaemNaSegundaLinhaEFechamComAJanela() {
        val j = WakeTrace.Janela(lentaMs = 30, janelaMs = 1_000)
        j.marcas += "ab_logo_leve_desligado" to 0L
        j.marcas += "logo_esmaece" to 1180L
        val t = WakeTrace.texto(j.fechar())
        assertEquals(t, "marcas: ab_logo_leve_desligado 0 ms, logo_esmaece 1180 ms", t.lines()[1])
        assertFalse(WakeTrace.texto(WakeTrace.Acordar(emptyList(), 3, 1, null)).contains("marcas:"))
    }

    @Test fun custosSaemNumaLinhaPropriaEForaDaJanelaNaoEntram() {
        val j = WakeTrace.Janela(janelaMs = 5_000)
        j.custo("cartoes_apps", 120L, 45L)
        j.custo("tarde", 6_000L, 9L)
        val t = WakeTrace.texto(j.fechar())
        assertTrue(t, t.contains("custos: cartoes_apps 45 ms@120\n"))
        assertFalse(t, t.contains("tarde"))
    }

    /** O teto que guarda o ganho do acordar (1525 ms na v496124, 576-682 ms da v501109 em diante). */
    @Test fun tetoDoAcordar() {
        val bom = WakeTrace.Acordar(listOf(Triple("receiver", 92L, 54L)), 672, 482, 104)
        assertEquals(null, WakeTrace.travou(bom))
        val v496124 = WakeTrace.Acordar(listOf(Triple("ViewRootHandler", 1026L, 205L), Triple("ec", 1787L, 153L)), 1525, 500, 54)
        val m = WakeTrace.travou(v496124)!!
        assertTrue(m, m.contains("1525 ms") && m.contains("ViewRootHandler 205 ms@1026"))
        assertTrue(WakeTrace.travou(WakeTrace.Acordar(listOf(Triple("x", 10L, 100L)), 300, 9, 50))!!.contains("x 100 ms"))
        assertTrue(WakeTrace.travou(WakeTrace.Acordar(emptyList(), 1001, 9, 50))!!.contains("1001 ms"))
        // Com as fotos da pilha ligadas os tempos incham: não avisa.
        assertEquals(null, WakeTrace.travou(v496124.copy(amostras = listOf("pilha" to 3))))
    }
}
