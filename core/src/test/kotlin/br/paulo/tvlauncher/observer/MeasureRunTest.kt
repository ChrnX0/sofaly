package br.paulo.tvlauncher.observer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasureRunTest {
    private val agora = 1_798_000_000_000L
    private val min = 60_000L
    private val marca = MeasureRun.mark(null, agora, 15)

    @Test fun venceSozinha() {
        assertTrue(MeasureRun.active(marca, agora))
        assertTrue(MeasureRun.active(marca, agora + 15 * min - 1))
        assertFalse(MeasureRun.active(marca, agora + 15 * min))
    }

    @Test fun prazoTemTeto() {
        assertEquals(agora + MeasureRun.MAX_MINUTES * min, MeasureRun.mark(null, agora, 10_000)!!.until)
    }

    @Test fun rodadaQueEncostaNaMedidaNaoConta() {
        assertTrue("dentro", MeasureRun.touches(marca, agora + min, agora + 2 * min))
        assertTrue("começou antes", MeasureRun.touches(marca, agora - 5 * min, agora + min))
        assertTrue("acabou depois do prazo", MeasureRun.touches(marca, agora + 14 * min, agora + 30 * min))
        assertTrue("a medida coube inteira na rodada", MeasureRun.touches(marca, agora - min, agora + 60 * min))
    }

    @Test fun rodadaDeAntesOuDeDepoisConta() {
        assertFalse(MeasureRun.touches(marca, agora - 5 * min, agora - 1))
        assertFalse(MeasureRun.touches(marca, agora + 15 * min, agora + 16 * min))
        assertFalse("sem marca", MeasureRun.touches(null, agora, agora + min))
    }

    @Test fun encerrarAntesDoPrazo() {
        val s = MeasureRun.mark(marca, agora + 5 * min, 0)!!
        assertFalse(MeasureRun.active(s, agora + 5 * min))
        assertTrue("a rodada que já estava suja continua marcada", MeasureRun.touches(s, agora + 4 * min, agora + 6 * min))
        assertFalse(MeasureRun.touches(s, agora + 6 * min, agora + 7 * min))
        assertNull(MeasureRun.mark(null, agora, 0))
        assertEquals("vencida, 0 não a estica", marca, MeasureRun.mark(marca, agora + 40 * min, 0))
    }

    @Test fun relogioErradoNaoEscondeLentidao() {
        // O relógio da TV pula no boot: marca "do futuro" ou longa demais não vale.
        assertFalse(MeasureRun.active(marca, agora - 24 * 60 * min))
        assertFalse(MeasureRun.touches(MeasureRun.Span(agora, agora + 48 * 60 * min), agora, agora + min))
    }
}
