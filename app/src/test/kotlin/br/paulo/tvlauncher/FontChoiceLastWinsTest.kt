package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.FontChoice
import br.paulo.tvlauncher.telas.RedeDeTeste
import java.io.File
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
import org.robolectric.shadows.ShadowLooper

/**
 * Trocar a fonte duas vezes seguidas (depuração de 24/12/2026): a primeira ainda estava baixando quando a pessoa voltou para
 * uma que já estava na TV, e ao terminar ela passava por cima da escolha nova.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class FontChoiceLastWinsTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @After fun limpa() {
        RedeDeTeste.desligar()
        File(ctx.filesDir, "fonts").deleteRecursively()
        FontChoice.choose(ctx, FontChoice.DEFAULT) {}
    }

    @Test fun valeAUltimaEscolhaNaoAQueChegouPorUltimo() {
        val pediu = CountDownLatch(1); val solta = CountDownLatch(1)
        RedeDeTeste.ligar { url ->
            if (!url.contains("google/fonts")) null else { pediu.countDown(); solta.await(20, TimeUnit.SECONDS); "\u0000\u0001\u0000\u0000fonte" }
        }
        val respostas = ArrayList<String>()
        FontChoice.choose(ctx, "lexend") { respostas += "lexend=$it" }
        assertTrue("começou a baixar", pediu.await(20, TimeUnit.SECONDS))
        FontChoice.choose(ctx, FontChoice.NUNITO) { respostas += "nunito=$it" }
        solta.countDown()
        val fim = System.currentTimeMillis() + 20_000
        while (!FontChoice.ready(ctx, FontChoice.byId("lexend")) && System.currentTimeMillis() < fim) Thread.sleep(10)
        assertTrue("a fonte ficou baixada para a próxima", FontChoice.ready(ctx, FontChoice.byId("lexend")))
        repeat(20) { Thread.sleep(10); ShadowLooper.idleMainLooper() }   // o aviso do fim do download, se vier
        assertEquals(FontChoice.NUNITO, FontChoice.currentId(ctx))
        assertEquals(listOf("nunito=true"), respostas)
    }
}
