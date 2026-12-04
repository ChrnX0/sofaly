package br.paulo.tvlauncher.image

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

/** decodeSized com jpeg565 (04/12/2026): JPEG sai em RGB_565 (metade da memória); PNG, que pode ter transparência, segue ARGB. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ImagesJpeg565Test {
    private fun bytes(formato: Bitmap.CompressFormat): ByteArray {
        val b = Bitmap.createBitmap(960, 720, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
        return ByteArrayOutputStream().also { b.compress(formato, 90, it) }.toByteArray()
    }

    private fun ler(dados: ByteArray, jpeg565: Boolean) =
        Images.decodeSized("teste", dados, SampleSize.Mode.WIDTH_HALF, 480, exactTarget = true, jpeg565 = jpeg565) { w, _ -> w > 0 }!!

    @Test fun jpegEmRgb565() {
        val b = ler(bytes(Bitmap.CompressFormat.JPEG), true)
        assertEquals(Bitmap.Config.RGB_565, b.config)
        assertEquals("continua no tamanho do cartão", 480, b.width)
    }

    @Test fun pngSegueArgb() = assertEquals(Bitmap.Config.ARGB_8888, ler(bytes(Bitmap.CompressFormat.PNG), true).config)

    @Test fun semAOpcaoNadaMuda() = assertEquals(Bitmap.Config.ARGB_8888, ler(bytes(Bitmap.CompressFormat.JPEG), false).config)
}
