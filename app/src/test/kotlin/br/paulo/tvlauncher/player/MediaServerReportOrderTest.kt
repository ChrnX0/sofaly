package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.telas.RedeDeTeste
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Ao sair do vídeo o player manda dois avisos seguidos ao Jellyfin/Plex: "tocando em X" e "parou". Com o primeiro lento na
 * rede, o "parou" não pode passar na frente: o servidor ficaria com a TV "assistindo" e a posição velha.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class MediaServerReportOrderTest {
    @After fun desligar() = RedeDeTeste.desligar()

    @Test fun oParouChegaDepoisDoTocando() {
        val chegaram = Collections.synchronizedList(ArrayList<String>())
        val fim = CountDownLatch(2)
        RedeDeTeste.ligar { url ->
            if ("/Sessions/Playing" !in url) return@ligar null
            if (url.endsWith("/Progress")) Thread.sleep(400)   // o primeiro pedido pega a rede lenta
            chegaram += url.substringAfterLast('/'); fim.countDown()
            "{}"
        }
        val ctx = RuntimeEnvironment.getApplication()
        val r = FontesMidia.Relato.Jelly(ContaMidia("j1", ContaMidia.JELLYFIN, "Casa", "http://192.0.2.1:8096", token = "t"), "abc")
        FontesMidia.informar(ctx, r, FontesMidia.Momento.TOCANDO, 60_000, 100_000, pausado = false)
        FontesMidia.informar(ctx, r, FontesMidia.Momento.PAROU, 61_000, 100_000, pausado = false)
        assertTrue("os dois avisos saíram", fim.await(10, TimeUnit.SECONDS))
        assertEquals(listOf("Progress", "Stopped"), chegaram.toList())
    }
}
