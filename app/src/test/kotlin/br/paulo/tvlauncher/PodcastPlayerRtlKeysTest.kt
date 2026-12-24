package br.paulo.tvlauncher

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.media3.exoplayer.ExoPlayer
import br.paulo.tvlauncher.listen.PodcastFeed
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * No player de podcast em árabe a ▶ do controle ia para o botão da esquerda, e a barra de tempo enchia da esquerda com o
 * tempo passado à direita (24/12/2026). Mede onde o botão, a barra cheia e o pino estão na tela.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class PodcastPlayerRtlKeysTest {
    private val servico = Robolectric.buildService(OuvirServico::class.java)
    @After fun depois() { servico.destroy() }

    private fun campo(nome: String) = PodcastPlayerActivity::class.java.getDeclaredField(nome).apply { isAccessible = true }

    private fun abrir(): PodcastPlayerActivity {
        val ep = OuvirServico.EpisodioTocando("https://exemplo.invalid/feed.xml", "Café com Ciência", "",
            PodcastFeed.Episodio("a", "Os vulcões", "", 1_763_000_000_000L, 2760, "https://exemplo.invalid/a.mp3", "audio/mpeg", 0, "", false, 0, 0, emptyList(), ""))
        OuvirServico::class.java.getDeclaredField("episodio").apply { isAccessible = true }.set(servico.create().get(), ep)
        val a = Robolectric.buildActivity(PodcastPlayerActivity::class.java,
            Intent(RuntimeEnvironment.getApplication(), PodcastPlayerActivity::class.java).putExtra("ep", ep.paraJson())).setup().visible().get()
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        return a
    }

    /** Quanto o foco anda na horizontal (em pixels da tela) com uma tecla, na fileira de botões. */
    private fun passo(tecla: Int): Int {
        val a = abrir()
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

    /** A barra desenhada: true em cada coluna de pixels com a cor da parte ouvida (na altura do meio dela). */
    private fun ouvida(barra: View): BooleanArray {
        val b = Bitmap.createBitmap(barra.width, barra.height, Bitmap.Config.ARGB_8888)
        barra.draw(Canvas(b))
        return BooleanArray(b.width) { b.getPixel(it, b.height / 2) == Estilo.ACENTO }
    }

    /** Com 1/4 ouvido: a parte cheia encosta no lado do tempo que passou, e a seta leva o ponto de agora para onde aponta. */
    private fun barraCombinaComOsTempos() {
        val a = abrir()
        val s = servico.get()
        val p = ExoPlayer.Builder(s).build()
        OuvirServico::class.java.getDeclaredField("player").apply { isAccessible = true }.set(s, p)
        try {
            fun redesenhar() { ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS) }
            p.seekTo(690_000); redesenhar()   // de 2760 s
            val barra = campo("barra").get(a) as View
            val passou = campo("passou").get(a) as View
            val falta = campo("falta").get(a) as View
            fun x(v: View) = IntArray(2).also { v.getLocationOnScreen(it) }[0]
            val passouNaDireita = x(passou) > x(falta)
            val cheia = ouvida(barra)
            assertEquals("1/4 da barra", 0.25, cheia.count { it } / cheia.size.toDouble(), 0.03)
            fun lado(c: BooleanArray, direita: Boolean) = c[if (direita) c.size - 10 else 10]
            assertTrue("cheia do lado do tempo que passou", lado(cheia, passouNaDireita))
            assertFalse("vazia do lado do que falta", lado(cheia, !passouNaDireita))
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))      // sobe para a barra
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
            assertEquals("a ▶ leva para a direita", if (passouNaDireita) 680_000L else 700_000L, p.currentPosition)
        } finally { p.release() }
    }

    @Test @Config(sdk = [34], qualifiers = "ar-ldrtl-w960dp-h540dp-land-television-xhdpi")
    fun emArabeABarraEncheDoLadoDoTempoQuePassou() = barraCombinaComOsTempos()

    @Test @Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    fun emPortuguesABarraSegueIgual() = barraCombinaComOsTempos()
}
