package br.paulo.tvlauncher.observer

import org.junit.Assert.assertEquals
import org.junit.Test

/** O resto do serviço de teclas espera o 1º quadro da HOME, ou o teto (AfterFirstFrame.kt, boot da Sala 08/12/2026). */
class FirstFrameGateTest {
    private class Fila {
        val itens = ArrayList<Pair<Long, () -> Unit>>()
        val post: (Long, () -> Unit) -> Unit = { ms, b -> itens += ms to b }
        /** Roda o que vence até [ms] (na ordem de vencimento, como a fila principal). */
        fun andar(ms: Long) {
            val vencidos = itens.filter { it.first <= ms }.sortedBy { it.first }
            itens.removeAll(vencidos.toSet()); vencidos.forEach { it.second() }
        }
    }

    @Test fun quadroSoltaAntesDoTetoERodaUmaVezSo() {
        val f = Fila(); val g = FirstFrameGate(f.post); var n = 0
        g.run(3_000) { n++ }
        assertEquals(0, n)
        g.release()
        f.andar(0); assertEquals(1, n)
        f.andar(3_000); assertEquals("o teto não roda de novo", 1, n)
    }

    @Test fun semQuadroOTetoRoda() {
        val f = Fila(); val g = FirstFrameGate(f.post); var n = 0
        g.run(3_000) { n++ }
        f.andar(2_999); assertEquals(0, n)
        f.andar(3_000); assertEquals(1, n)
        g.release(); f.andar(0); assertEquals("o quadro depois do teto não roda de novo", 1, n)
    }

    @Test fun homeJaDesenhadaRodaNaHora() {
        val f = Fila(); val g = FirstFrameGate(f.post); var n = 0
        g.release()
        g.run(3_000) { n++ }
        assertEquals(1, n)
        assertEquals(0, f.itens.size)
    }

    @Test fun releaseNaoRodaDentroDoQuadro() {
        val f = Fila(); val g = FirstFrameGate(f.post); var n = 0
        g.run(3_000) { n++ }
        g.release()
        assertEquals("solta pela fila, não dentro do quadro", 0, n)
    }
}
