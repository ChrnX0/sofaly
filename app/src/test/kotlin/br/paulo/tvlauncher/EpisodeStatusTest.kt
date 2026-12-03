package br.paulo.tvlauncher

import br.paulo.tvlauncher.listen.EpisodeStatus
import br.paulo.tvlauncher.listen.EpisodeStatus.Kind
import br.paulo.tvlauncher.listen.EpisodeStatus.Live
import br.paulo.tvlauncher.listen.Podcasts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Caça 03/12/2026 (Sala): o episódio do player diz "Tocando agora" só tocando; pausado diz "Pausado" e quanto falta. */
class EpisodeStatusTest {
    private fun gravada(ms: Long, dur: Long = 3_600_000, ouvido: Boolean = false) = Podcasts.Posicao("f", "g", ms, dur, ouvido, 1)

    @Test
    fun pausadoNaoDizTocando() {
        val s = EpisodeStatus.of(Live(paused = true, posMs = 600_000, durMs = 3_600_000), gravada(300_000))
        assertEquals(Kind.PAUSED, s.kind)
        assertEquals(3_000_000L, s.remainingMs)   // pela posição de agora, não pela gravada (atrasada)
        assertEquals(600_000f / 3_600_000f, s.progress!!, 0.0001f)
    }

    @Test
    fun tocandoDizTocando() {
        val s = EpisodeStatus.of(Live(paused = false, posMs = 900_000, durMs = 3_600_000), gravada(300_000))
        assertEquals(Kind.PLAYING, s.kind)
        assertEquals(0.25f, s.progress!!, 0.0001f)
    }

    @Test
    fun continuarDepoisDePausarVoltaATocar() {
        // pausar -> continuar: o mesmo episódio passa de PAUSED a PLAYING, sem nada gravado no meio
        val g = gravada(300_000)
        assertEquals(Kind.PAUSED, EpisodeStatus.of(Live(true, 300_000, 3_600_000), g).kind)
        assertEquals(Kind.PLAYING, EpisodeStatus.of(Live(false, 301_000, 3_600_000), g).kind)
    }

    @Test
    fun playerAindaAbrindoUsaAGravada() {
        val s = EpisodeStatus.of(Live(paused = true, posMs = 0, durMs = 0), gravada(1_800_000))
        assertEquals(Kind.PAUSED, s.kind)
        assertEquals(1_800_000L, s.remainingMs)
        assertEquals(0.5f, s.progress!!, 0.0001f)
        val semNada = EpisodeStatus.of(Live(paused = true, posMs = 0, durMs = 0), null)
        assertEquals(0L, semNada.remainingMs)
        assertNull(semNada.progress)
    }

    @Test
    fun paradoOuNoFimValeOGravado() {
        // Parado ou no fim o serviço solta o episódio: sem Live, nada de "Tocando agora" nem "Pausado".
        assertEquals(Kind.LISTENED, EpisodeStatus.of(null, gravada(3_590_000, ouvido = true)).kind)
        val r = EpisodeStatus.of(null, gravada(600_000))
        assertEquals(Kind.REMAINING, r.kind)
        assertEquals(3_000_000L, r.remainingMs)
        assertEquals(Kind.DURATION, EpisodeStatus.of(null, gravada(10_000)).kind)   // menos de 30 s: não conta
        assertEquals(Kind.DURATION, EpisodeStatus.of(null, null).kind)
    }
}
