package br.paulo.tvlauncher.alarm

import br.paulo.tvlauncher.alarm.SleepNoise.Kind
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepNoiseTest {
    private fun corr1(a: ShortArray): Double {   // correlação entre amostras vizinhas: ~0 = chiado agudo, perto de 1 = grave macio
        var xy = 0.0; var xx = 0.0
        for (i in 1 until a.size) { xy += a[i].toDouble() * a[i - 1]; xx += a[i].toDouble() * a[i] }
        return xy / xx
    }

    @Test fun tamanhoPicoEMesmaSemente() {
        for (k in Kind.values()) {
            val a = SleepNoise.loop(k, 4, seed = 7)
            assertEquals(4 * SleepNoise.RATE, a.size)
            val pico = a.maxOf { abs(it.toInt()) }
            assertTrue("$k pico $pico", pico in (SleepNoise.PEAK - 5)..SleepNoise.PEAK)
            assertArrayEquals("$k não repete com a mesma semente", a, SleepNoise.loop(k, 4, seed = 7))
        }
        assertFalse(SleepNoise.loop(Kind.WHITE, 2, 1).contentEquals(SleepNoise.loop(Kind.WHITE, 2, 2)))
    }

    @Test fun osQuatroSomamDiferentes() {
        val b = corr1(SleepNoise.loop(Kind.WHITE, 6)); val p = corr1(SleepNoise.loop(Kind.PINK, 6))
        val m = corr1(SleepNoise.loop(Kind.BROWN, 6)); val c = corr1(SleepNoise.loop(Kind.RAIN, 6))
        assertTrue("branco ~0: $b", abs(b) < 0.1)
        assertTrue("rosa entre branco e marrom: $p", p in 0.4..0.97)
        assertTrue("marrom é o mais macio: $m", m > 0.97 && m > p)
        assertTrue("chuva é mais aguda que rosa: $c vs $p", c < p)
    }

    @Test fun oTrechoEmendaSemEstalo() {
        for (k in Kind.values()) {
            val a = SleepNoise.loop(k, 6)
            var soma = 0.0
            for (i in 1 until a.size) soma += abs(a[i] - a[i - 1].toInt())
            val tipico = soma / (a.size - 1)
            val salto = abs(a.first() - a.last().toInt())
            assertTrue("$k: salto na emenda $salto contra passo típico $tipico", salto < tipico * 12 + 200)
        }
    }

    @Test fun naoEMudoNemConstante() {
        for (k in Kind.values()) {
            val a = SleepNoise.loop(k, 3)
            assertTrue("$k tem variação", a.toSet().size > 500)
        }
    }

    @Test fun nomesDoAdbEDaVoz() {
        assertEquals(Kind.RAIN, SleepNoise.parse(" Chuva "))
        assertEquals(Kind.WHITE, SleepNoise.parse("white"))
        assertEquals(Kind.PINK, SleepNoise.parse("rosa"))
        assertEquals(Kind.BROWN, SleepNoise.parse("MARROM"))
        assertNull(SleepNoise.parse("trovão"))
        assertNull(SleepNoise.parse(null))
        assertNotNull(SleepNoise.parse("rain"))
    }

    @Test fun descidaDeVolumeVaiDeUmAZero() {
        assertEquals(1f, SleepNoise.fadeVolume(0, 20), 0f)
        assertEquals(0.5f, SleepNoise.fadeVolume(10, 20), 0.001f)
        assertEquals(0f, SleepNoise.fadeVolume(20, 20), 0f)
        assertEquals(0f, SleepNoise.fadeVolume(0, 0), 0f)
        val v = (0..20).map { SleepNoise.fadeVolume(it, 20) }
        assertTrue("só desce", v.zipWithNext().all { (a, b) -> b <= a })
    }

    @Test(expected = IllegalArgumentException::class) fun duracaoAbsurdaRecusa() { SleepNoise.loop(Kind.WHITE, 0) }
}
