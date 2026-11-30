package br.paulo.tvlauncher.telas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import br.paulo.tvlauncher.image.BakedGradient
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Véus de tela cheia como fita pronta esticada (BakedGradient, 30/11/2026): o desenho tem de sair igual ao degradê
 * calculado a cada quadro (GradientDrawable), com os véus reais do descanso (SleepingHome), da galeria (Fundos), da lista de canais e da cortina do vídeo.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class BakedGradientTest {

    private fun pintar(w: Int, h: Int, fundo: Int, d: android.graphics.drawable.Drawable): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.drawColor(fundo)
        d.setBounds(0, 0, w, h); d.draw(c)
        return b
    }

    /** Maior diferença de canal entre os dois desenhos, sobre um fundo claro (onde um véu errado mais aparece). */
    private fun maiorDiferenca(o: GradientDrawable.Orientation, cores: IntArray, w: Int, h: Int): Int {
        val res = RuntimeEnvironment.getApplication().resources
        val velho = pintar(w, h, 0xFFE8D8B0.toInt(), GradientDrawable(o, cores))
        val novo = pintar(w, h, 0xFFE8D8B0.toInt(), BakedGradient.of("telas/BakedGradientTest", res, o, cores))
        var pior = 0
        for (y in 0 until h) for (x in 0 until w) {
            val a = velho.getPixel(x, y); val b = novo.getPixel(x, y)
            for (s in intArrayOf(16, 8, 0)) pior = maxOf(pior, abs(((a shr s) and 0xFF) - ((b shr s) and 0xFF)))
        }
        return pior
    }

    @Test fun veusIguaisAoDegradeCalculado() {
        val casos = listOf(
            Triple(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x73000000, 0x1A000000, 0x1A000000, 0x8C000000.toInt()), 540),
            Triple(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x000A0C08, 0x000A0C08, 0x000A0C08, 0xDB080907.toInt()), 540),
            Triple(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xB30A0C08.toInt(), 0x800A0C08.toInt(), 0x000A0C08), 260),
            Triple(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xCC1E1E1E.toInt(), 0x001E1E1E), 540),
            Triple(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xFF1E1E1E.toInt(), 0xA01E1E1E.toInt(), 0x201E1E1E), 540),
            Triple(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF1E1E1E.toInt(), 0xFF1E1E1E.toInt(), 0xB01E1E1E.toInt(), 0x701E1E1E), 540),
        )
        for ((o, cores, h) in casos) {
            val d = maiorDiferenca(o, cores, 960, h)
            assertTrue("$o ${cores.joinToString { Integer.toHexString(it) }}: diferença $d", d <= 3)
        }
    }
}
