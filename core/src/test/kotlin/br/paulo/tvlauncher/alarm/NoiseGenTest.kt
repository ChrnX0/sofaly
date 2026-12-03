package br.paulo.tvlauncher.alarm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoiseGenTest {
    private fun bloco(t: NoiseGen.Tipo, n: Int = 44_100, seed: Long = 7): ShortArray =
        ShortArray(n).also { NoiseGen(t, seed).preencher(it) }

    /** Energia das diferenças entre amostras vizinhas dividida pela energia do sinal: alta = agudo, baixa = grave. */
    private fun agudez(x: ShortArray): Double {
        var d = 0.0; var e = 0.0
        for (i in 1 until x.size) { val a = x[i].toDouble(); val b = x[i - 1].toDouble(); d += (a - b) * (a - b); e += a * a }
        return d / e
    }

    @Test fun mesmaSementeDaMesmoRuido() {
        for (t in NoiseGen.Tipo.entries) assertArrayEquals(bloco(t, 4_000, 3), bloco(t, 4_000, 3))
    }

    @Test fun nuncaPassaDoTetoDeVolume() {
        val teto = (NoiseGen.AMPLITUDE * Short.MAX_VALUE).toInt() + 1
        for (t in NoiseGen.Tipo.entries) assertTrue("$t passou do teto", bloco(t).all { Math.abs(it.toInt()) <= teto })
    }

    @Test fun naoEhSilencioNemTemNivelContinuo() {
        for (t in NoiseGen.Tipo.entries) {
            val x = bloco(t)
            assertTrue("$t mudo", x.any { it.toInt() != 0 })
            assertTrue("$t com nível contínuo", Math.abs(x.map { it.toDouble() }.average()) < 0.05 * Short.MAX_VALUE)
        }
    }

    @Test fun brancoEhMaisAgudoQueRosaQueMarrom() {
        val b = agudez(bloco(NoiseGen.Tipo.WHITE)); val r = agudez(bloco(NoiseGen.Tipo.PINK)); val m = agudez(bloco(NoiseGen.Tipo.BROWN))
        assertTrue("branco $b > rosa $r", b > r)
        assertTrue("rosa $r > marrom $m", r > m)
    }

    @Test fun osIdsGravadosContinuamOsMesmos() {
        assertEquals(NoiseGen.Tipo.WHITE, NoiseGen.Tipo.de(1)); assertEquals(NoiseGen.Tipo.BROWN, NoiseGen.Tipo.de(3))
        assertEquals(null, NoiseGen.Tipo.de(0)); assertEquals(null, NoiseGen.Tipo.de(9))
    }
}
