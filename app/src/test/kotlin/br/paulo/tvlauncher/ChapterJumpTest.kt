package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** O ⏭/⏮ de capítulo vale igual no vídeo e no podcast (uma regra só, 30/11/2026). */
class ChapterJumpTest {
    private val inicios = listOf(0L, 95_500L, 1_200_000L)

    @Test fun proximoComFolgaDoSeek() {
        assertEquals(1_200_000L, ChapterJump.next(inicios, 100_000))
        assertEquals(95_500L, ChapterJump.next(inicios, 0))
        // o seek caiu 400 ms antes do começo pedido: o ⏭ seguinte não repete o mesmo capítulo
        assertEquals(1_200_000L, ChapterJump.next(inicios, 95_100))
        assertNull(ChapterJump.next(inicios, 1_300_000))
        assertNull(ChapterJump.next(emptyList(), 0))
    }

    @Test fun anteriorComoFaixaDeMusica() {
        assertEquals(95_500L, ChapterJump.previous(inicios, 200_000))   // dentro do capítulo: volta ao começo dele
        assertEquals(0L, ChapterJump.previous(inicios, 96_000))         // logo no começo: vai ao anterior
        assertEquals(0L, ChapterJump.previous(inicios, 1_000))          // no primeiro: o começo dele
        assertNull(ChapterJump.previous(listOf(5_000L), 1_000))         // antes do primeiro
    }

    @Test fun videoEPodcastDaoOMesmoSalto() {
        val podcast = inicios.mapIndexed { i, s -> br.paulo.tvlauncher.listen.Capitulos.Capitulo(s, "c$i") }
        val video = inicios.mapIndexed { i, s ->
            br.paulo.tvlauncher.player.Capitulos.Capitulo(s, inicios.getOrElse(i + 1) { 2_000_000L }, "c$i") }
        for (pos in listOf(0L, 1_000L, 95_100L, 96_000L, 200_000L, 1_199_500L, 1_300_000L)) {
            assertEquals("⏭ em $pos", br.paulo.tvlauncher.listen.Capitulos.proximo(podcast, pos) ?: -1L,
                br.paulo.tvlauncher.player.Capitulos.proximo(video, pos))
            assertEquals("⏮ em $pos", br.paulo.tvlauncher.listen.Capitulos.anterior(podcast, pos) ?: 0L,
                br.paulo.tvlauncher.player.Capitulos.anterior(video, pos))
        }
    }
}
