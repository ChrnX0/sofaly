package br.paulo.tvlauncher.listen

import br.paulo.tvlauncher.listen.SleepNoise.Cor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/** Ruído para dormir: o gerador, o timer, a curva do volume e o volume de partida ([SleepNoise]). */
class SleepNoiseTest {
    private fun amostras(cor: Cor, segundos: Int = 10): FloatArray =
        FloatArray(SleepNoise.TAXA * segundos).also { SleepNoise.Gerador(cor).encher(it) }

    private fun rms(a: FloatArray) = sqrt(a.sumOf { (it * it).toDouble() } / a.size)

    /** Energia da diferença entre amostras vizinhas sobre a energia do sinal: ~2 no branco, menor quanto mais grave. */
    private fun agudeza(a: FloatArray): Double {
        var d = 0.0; var s = 0.0
        for (i in 1 until a.size) { val x = (a[i] - a[i - 1]).toDouble(); d += x * x; s += a[i].toDouble() * a[i] }
        return d / s
    }

    @Test fun ficaEntreMenosUmEUmSemNaN() {
        for (c in Cor.entries) {
            val a = amostras(c)
            assertTrue("$c tem NaN", a.none { it.isNaN() || it.isInfinite() })
            assertTrue("$c passa de 1", a.all { it in -1f..1f })
        }
    }

    @Test fun volumeDeCadaCorParecido() {
        for (c in Cor.entries) {
            val r = rms(amostras(c))
            assertTrue("$c rms $r", r in 0.08..0.35)
        }
    }

    @Test fun cadaCorTemSeuGrave() {
        val branco = agudeza(amostras(Cor.BRANCO))
        val rosa = agudeza(amostras(Cor.ROSA))
        val marrom = agudeza(amostras(Cor.MARROM))
        assertEquals(2.0, branco, 0.1)
        assertTrue("rosa $rosa < branco $branco", rosa < branco * 0.6)
        assertTrue("marrom $marrom < rosa $rosa", marrom < rosa * 0.3)
    }

    @Test fun mesmaSementeMesmoSom() {
        val a = FloatArray(1000).also { SleepNoise.Gerador(Cor.ROSA, 7).encher(it) }
        val b = FloatArray(1000).also { SleepNoise.Gerador(Cor.ROSA, 7).encher(it) }
        assertTrue(a.contentEquals(b))
    }

    @Test fun marromNaoDeriva() {
        // 5 minutos: o integrador com vazamento volta sempre para perto do zero (sem "zumbido" de corrente contínua).
        val a = FloatArray(SleepNoise.TAXA * 300).also { SleepNoise.Gerador(Cor.MARROM).encher(it) }
        val media = a.sumOf { it.toDouble() } / a.size
        assertTrue("média $media", kotlin.math.abs(media) < 0.02)
    }

    @Test fun duracaoDoTimer() {
        val ini = 23 * 60; val fim = 7 * 60
        assertEquals(15 * 60_000L, SleepNoise.duracaoMs(15, 13 * 60, ini, fim))
        assertEquals(90 * 60_000L, SleepNoise.duracaoMs(90, 2 * 60, ini, fim))
        assertEquals(0L, SleepNoise.duracaoMs(SleepNoise.SEM_TIMER, 2 * 60, ini, fim))
        // 01:30 até 07:00 = 330 min.
        assertEquals(330 * 60_000L, SleepNoise.duracaoMs(SleepNoise.ATE_FIM_DA_NOITE, 90, ini, fim))
        // 23:30 até 07:00 passa da meia-noite: 450 min.
        assertEquals(450 * 60_000L, SleepNoise.duracaoMs(SleepNoise.ATE_FIM_DA_NOITE, 23 * 60 + 30, ini, fim))
        // Fora da noite: nunca "daqui a 16 horas".
        assertNull(SleepNoise.duracaoMs(SleepNoise.ATE_FIM_DA_NOITE, 15 * 60, ini, fim))
        // No minuto exato do fim, a noite já acabou.
        assertNull(SleepNoise.duracaoMs(SleepNoise.ATE_FIM_DA_NOITE, fim, ini, fim))
        // Noite vazia (início igual ao fim).
        assertNull(SleepNoise.duracaoMs(SleepNoise.ATE_FIM_DA_NOITE, 60, 22 * 60, 22 * 60))
        // Noite que não passa da meia-noite (01:00-05:00).
        assertEquals(60 * 60_000L, SleepNoise.duracaoMs(SleepNoise.ATE_FIM_DA_NOITE, 4 * 60, 60, 5 * 60))
        assertNull(SleepNoise.duracaoMs(-7, 60, ini, fim))
    }

    @Test fun opcoesDaLista() {
        assertEquals(listOf(SleepNoise.ATE_FIM_DA_NOITE, 15, 30, 60, 90, SleepNoise.SEM_TIMER), SleepNoise.opcoes(true))
        assertEquals(listOf(15, 30, 60, 90, SleepNoise.SEM_TIMER), SleepNoise.opcoes(false))
    }

    @Test fun curvaDoVolume() {
        val alvo = SleepNoise.GANHO_INICIAL
        val total = 60 * 60_000L
        assertEquals(0f, SleepNoise.ganho(0, total), 0f)
        assertEquals(0f, SleepNoise.ganho(total, total), 0f)
        assertEquals(0f, SleepNoise.ganho(total + 5_000, total), 0f)
        assertEquals(alvo / 2, SleepNoise.ganho(SleepNoise.SUBIDA_MS / 2, total), 1e-4f)
        assertEquals(alvo, SleepNoise.ganho(total / 2, total), 1e-6f)
        // Descida = 10 min (1/3 de 60 min passaria disso): aos 50 min ainda está cheio, aos 55 na metade.
        assertEquals(alvo, SleepNoise.ganho(50 * 60_000L, total), 1e-6f)
        assertEquals(alvo / 2, SleepNoise.ganho(55 * 60_000L, total), 1e-4f)
        // Sem timer: só a subida.
        assertEquals(alvo, SleepNoise.ganho(10 * 3_600_000L, 0), 0f)
        assertTrue(SleepNoise.acabou(total, total))
        assertTrue(!SleepNoise.acabou(total, 0))
    }

    @Test fun descidaNuncaSobe() {
        for (min in SleepNoise.TIMER_MIN + 330) {
            val total = min * 60_000L
            var antes = Float.MAX_VALUE
            var t = SleepNoise.SUBIDA_MS
            while (t <= total) {
                val g = SleepNoise.ganho(t, total)
                assertTrue("$min min, t=$t: $g > $antes", g <= antes + 1e-7f)
                if (t >= total - minOf(SleepNoise.DESCIDA_MAX_MS, total / 3)) antes = g   // da descida em diante
                t += 1_000
            }
            assertEquals(0f, SleepNoise.ganho(total, total), 0f)
        }
        // Timer de 15 min: a descida é 1/3 dele (5 min).
        val t15 = 15 * 60_000L
        assertEquals(SleepNoise.GANHO_INICIAL, SleepNoise.ganho(10 * 60_000L, t15), 1e-6f)
        assertTrue(SleepNoise.ganho(12 * 60_000L, t15) < SleepNoise.GANHO_INICIAL)
    }

    @Test fun volumeDePartidaNuncaSobe() {
        for (max in listOf(0, 15, 25, 100)) for (atual in 0..max) for (teto in listOf(null, 0, 20, 30, 50, 80, 100)) {
            val v = SleepNoise.volumeInicial(atual, max, teto)
            assertTrue("atual=$atual max=$max teto=$teto -> $v", v <= atual && v >= 0)
        }
        assertEquals(80, SleepNoise.volumeInicial(80, 100, null))   // de dia (sem teto) não mexe
        assertEquals(20, SleepNoise.volumeInicial(80, 100, 20))
        assertEquals(10, SleepNoise.volumeInicial(10, 100, 50))
        assertEquals(0, SleepNoise.volumeInicial(0, 100, null))
        // Teto 0% não cala a TV de vez: fica no mínimo audível.
        assertEquals(1, SleepNoise.volumeInicial(12, 15, 0))
    }

    @Test fun minutosQueFaltam() {
        assertEquals(0, SleepNoise.minutosRestantes(0, 1000))
        assertEquals(0, SleepNoise.minutosRestantes(500, 1000))
        assertEquals(1, SleepNoise.minutosRestantes(1000 + 1, 1000))
        assertEquals(30, SleepNoise.minutosRestantes(1000 + 30 * 60_000L, 1000))
    }

    // ---- Revisão do #809 ----

    @Test fun trocarOTimerNoFimDevagarNaoPulaOVolume() {
        val bloco = 100L
        // No fim devagar (~0,03) a pessoa escolheu "Desligado": o alvo volta a 0,35, mas sobe devagar.
        var g = 0.03f
        val passos = mutableListOf<Float>()
        repeat(200) { g = SleepNoise.suavizar(g, SleepNoise.GANHO_INICIAL, bloco); passos += g }
        assertTrue(passos.first() - 0.03f <= SleepNoise.subidaMaxima(bloco) + 1e-6f)
        assertEquals(SleepNoise.GANHO_INICIAL, passos.last(), 1e-6f)
        // Do mínimo ao alvo leva o mesmo que a subida do começo (8 s), não 100 ms.
        val blocosAteOAlvo = passos.indexOfFirst { it >= SleepNoise.GANHO_INICIAL - 1e-6f } + 1
        assertTrue("$blocosAteOAlvo", blocosAteOAlvo >= 70)
        // Descer não tem freio: o fim devagar segue igual.
        assertEquals(0.01f, SleepNoise.suavizar(0.3f, 0.01f, bloco), 1e-6f)
    }

    @Test fun volumeVoltaNoFimSoSeNinguemMexeu() {
        assertEquals(60, SleepNoise.volumeDeVolta(antes = 60, posto = 20, atual = 20, noite = false))
        assertEquals(null, SleepNoise.volumeDeVolta(60, 20, 35, false))   // a pessoa mudou o volume: fica o dela
        assertEquals(null, SleepNoise.volumeDeVolta(60, 20, 20, true))    // de madrugada a TV não sobe sozinha
        assertEquals(null, SleepNoise.volumeDeVolta(-1, -1, 20, false))   // o ruído não baixou nada
    }

    @Test fun dormirPrimeiroSoANoiteParaQuemJaUsou() {
        assertTrue(SleepNoise.dormirPrimeiro(naNoite = true, jaUsouRuido = true))
        assertEquals(false, SleepNoise.dormirPrimeiro(naNoite = true, jaUsouRuido = false))   // nunca usou: rádios dele primeiro
        assertEquals(false, SleepNoise.dormirPrimeiro(naNoite = false, jaUsouRuido = true))   // de dia: depois das Recentes
    }
}
