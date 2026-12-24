package br.paulo.tvlauncher

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import br.paulo.tvlauncher.listen.PodcastFeed
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/** No player de podcast em árabe a ▶ do controle ia para o botão da esquerda (24/12/2026). Mede onde o botão está na tela. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class PodcastPlayerRtlKeysTest {
    private val servico = Robolectric.buildService(OuvirServico::class.java)
    @After fun depois() { servico.destroy() }

    private fun campo(nome: String) = PodcastPlayerActivity::class.java.getDeclaredField(nome).apply { isAccessible = true }

    /** Quanto o foco anda na horizontal (em pixels da tela) com uma tecla, na fileira de botões. */
    private fun passo(tecla: Int): Int {
        val ep = OuvirServico.EpisodioTocando("https://exemplo.invalid/feed.xml", "Café com Ciência", "",
            PodcastFeed.Episodio("a", "Os vulcões", "", 1_763_000_000_000L, 2760, "https://exemplo.invalid/a.mp3", "audio/mpeg", 0, "", false, 0, 0, emptyList(), ""))
        OuvirServico::class.java.getDeclaredField("episodio").apply { isAccessible = true }.set(servico.create().get(), ep)
        val a = Robolectric.buildActivity(PodcastPlayerActivity::class.java,
            Intent(RuntimeEnvironment.getApplication(), PodcastPlayerActivity::class.java).putExtra("ep", ep.paraJson())).setup().visible().get()
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        val fileira = campo("botoes").get(a) as ViewGroup
        fun x(): Int = IntArray(2).also { (fileira.getChildAt(campo("botao").getInt(a)) as View).getLocationOnScreen(it) }[0]
        assertTrue("a fileira foi medida", fileira.width > 0)
        val antes = x()
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, tecla))
        return x() - antes
    }

    @Test @Config(sdk = [34], qualifiers = "ar-ldrtl-w960dp-h540dp-land-television-xhdpi")
    fun emArabeASetaVaiParaOLadoQueAponta() { assertTrue(passo(KeyEvent.KEYCODE_DPAD_RIGHT) > 0) }

    @Test @Config(sdk = [34], qualifiers = "ar-ldrtl-w960dp-h540dp-land-television-xhdpi")
    fun emArabeAEsquerdaVaiParaAEsquerda() { assertTrue(passo(KeyEvent.KEYCODE_DPAD_LEFT) < 0) }

    @Test @Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    fun emPortuguesSegueIgual() { assertTrue(passo(KeyEvent.KEYCODE_DPAD_RIGHT) > 0) }
}
