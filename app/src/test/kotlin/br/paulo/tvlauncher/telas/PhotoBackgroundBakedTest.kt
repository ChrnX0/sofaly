package br.paulo.tvlauncher.telas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import br.paulo.tvlauncher.home.PhotoBackground
import br.paulo.tvlauncher.home.StripBackground
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Fundo da HOME (barra única) pintado uma vez numa imagem pronta (30/11/2026, otimização geral): o quadro desenha a
 * imagem pronta esticada; aqui ele é comparado com o desenho direto (foto + véus a cada quadro, como era antes).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class PhotoBackgroundBakedTest {

    /** Uma "foto" com detalhe (degradê + xadrez), 16:9 como as da barra, em RGB_565 como o PhotoBackground lê. */
    private fun foto(): Bitmap {
        val w = 320; val h = 180
        val px = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            val xadrez = if ((x / 9 + y / 7) % 2 == 0) 40 else 0
            val r = (x * 255 / w + xadrez).coerceAtMost(255); val g = (y * 255 / h); val b = ((x + y) * 3 % 256)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.RGB_565, false)
    }

    private fun fundo(w: Int, h: Int): PhotoBackground {
        // Sem ler o arquivo (no Robolectric a leitura do asset não chega à view): a foto entra direto no campo.
        val v = PhotoBackground(RuntimeEnvironment.getApplication(), StripBackground.Choice.THEME) { }
        PhotoBackground::class.java.getDeclaredField("foto").apply { isAccessible = true }.set(v, foto())
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        return v
    }

    /** Quanto o pixel novo sai da faixa [menor, maior] dos 9 vizinhos no desenho direto (reamostragem de fração de pixel). */
    private fun diferencaVizinha(novo: Bitmap, velho: Bitmap): Pair<Int, String> {
        var pior = 0; var onde = ""
        for (y in 1 until novo.height - 1) for (x in 1 until novo.width - 1) {
            val p = novo.getPixel(x, y)
            for (s in intArrayOf(16, 8, 0)) {
                var lo = 255; var hi = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val v = (velho.getPixel(x + dx, y + dy) shr s) and 0xFF
                    if (v < lo) lo = v
                    if (v > hi) hi = v
                }
                val c = (p shr s) and 0xFF
                val d = maxOf(0, lo - c, c - hi)
                if (d > pior) { pior = d; onde = "($x,$y) novo=#%06X direto=#%06X".format(p and 0xFFFFFF, velho.getPixel(x, y) and 0xFFFFFF) }
            }
        }
        return pior to onde
    }

    @Test fun prontaIgualAoDesenhoDireto() {
        for ((w, h) in listOf(480 to 270, 400 to 300)) {
            val v = fundo(w, h)
            val novo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val direto = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(novo))
            v.desenharDireto(Canvas(direto))
            // a foto precisa ter carregado: sem ela os dois seriam só o Noite e o teste não provaria nada
            val centro = direto.getPixel(w / 2, h / 3) and 0xFFFFFF
            assertTrue("foto não carregou ($w x $h)", centro != (br.paulo.tvlauncher.DesignTokens.NIGHT and 0xFFFFFF))
            val (pior, onde) = diferencaVizinha(novo, direto)
            assertTrue("$w x $h: diferença $pior em $onde", pior <= 8)
        }
    }

    @Test fun prontaFeitaUmaVez() {
        val v = fundo(480, 270)
        val campo = PhotoBackground::class.java.getDeclaredField("pronta").apply { isAccessible = true }
        v.draw(Canvas(Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)))
        val primeira = campo.get(v)
        v.draw(Canvas(Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)))
        assertTrue("pronta depois do 1º quadro", primeira != null)
        assertTrue("2º quadro reaproveita a imagem", campo.get(v) === primeira)
    }
}
