package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.ContinueOption
import br.paulo.tvlauncher.home.HomeContinue
import br.paulo.tvlauncher.listen.Podcasts
import br.paulo.tvlauncher.listen.Radios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "Continuar" da HOME (checklist 2), a parte de dados: o 1º item de cada mundo retoma o último uso. Aqui vale o que a
 * HOME lê de verdade (HomeContinue.load): a última rádio, o podcast parado no meio e quantos você segue; de fábrica o
 * Continuar fica escondido e só os ids que retomam de onde parou entram (ContinueOption). Como o card aparece desenhado
 * na Sala só se vê lá (a Revisão tem a prova de 04/12).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class HomeContinueTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    private fun pos(feed: String, ms: Long, ouvido: Boolean = false, em: Long = 1L, titulo: String = "Ep") =
        Podcasts.Posicao(feed, "g-$feed-$em", ms, 600_000L, ouvido, em, titulo, "Pod $feed")

    @Test fun semNadaOuvidoNaoHaOQueContinuar() {
        val c = HomeContinue.load(ctx, 3)
        assertNull(c.radio); assertNull(c.podcast); assertEquals(0, c.followedPodcasts); assertTrue(c.media.isEmpty())
    }

    @Test fun ultimaRadioVoltaComQuandoTocou() {
        val antes = System.currentTimeMillis()
        Radios.anotarUltima(ctx, Radios.Radio("r1", "Rádio Um", "https://exemplo.invalid/r1"))
        val (radio, quando) = HomeContinue.load(ctx, 3).radio!!
        assertEquals("Rádio Um", radio.nome)
        assertTrue("guardou a hora em que tocou", quando >= antes)
        Radios.anotarUltima(ctx, Radios.Radio("r2", "Rádio Dois", "https://exemplo.invalid/r2"))
        assertEquals("a última troca a anterior", "Rádio Dois", HomeContinue.load(ctx, 3).radio!!.first.nome)
    }

    @Test fun podcastParadoNoMeioSoDeQuemVoceSegue() {
        Podcasts.editarAssinaturas(ctx) { listOf(Podcasts.Assinatura("https://a.invalid/feed", "A"), Podcasts.Assinatura("https://b.invalid/feed", "B")) }
        Podcasts.guardarPosicao(ctx, pos("https://a.invalid/feed", ms = 120_000L, em = 10L, titulo = "Antigo"))
        Podcasts.guardarPosicao(ctx, pos("https://b.invalid/feed", ms = 200_000L, em = 20L, titulo = "Novo"))
        Podcasts.guardarPosicao(ctx, pos("https://c.invalid/feed", ms = 300_000L, em = 30L, titulo = "Não sigo"))
        Podcasts.guardarPosicao(ctx, pos("https://a.invalid/feed", ms = 5_000L, em = 40L, titulo = "Começou agora").copy(guid = "outro"))
        val c = HomeContinue.load(ctx, 3)
        assertEquals(2, c.followedPodcasts)
        assertEquals("o mais recente entre os seguidos, ignorando o que não segue e o de menos de 30 s", "Novo", c.podcast!!.titulo)
        assertEquals(200_000L, c.podcast!!.ms)
    }

    @Test fun episodioOuvidoATeraNaoContinua() {
        Podcasts.editarAssinaturas(ctx) { listOf(Podcasts.Assinatura("https://a.invalid/feed", "A")) }
        Podcasts.guardarPosicao(ctx, pos("https://a.invalid/feed", ms = 590_000L, ouvido = true))
        assertNull(HomeContinue.load(ctx, 3).podcast)
    }

    @Test fun deFabricaEscondidoEOsIdsQueRetomamEntram() {
        assertFalse("de fábrica o Continuar fica escondido", ContinueOption.on(ctx))
        ContinueOption.set(ctx, true); assertTrue(ContinueOption.on(ctx))
        for (id in listOf("c:tv", "c:serie", "c:filme", "c:radio", "c:podcast", "c:midia:com.exemplo")) assertTrue(id, ContinueOption.keeps(id))
        assertFalse(ContinueOption.keeps("c:jogo")); assertFalse(ContinueOption.keeps("app:yt"))
        assertNotNull(HomeContinue.load(ctx, 0))
    }
}
