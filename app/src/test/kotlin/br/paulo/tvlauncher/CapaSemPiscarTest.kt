package br.paulo.tvlauncher

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.view.View
import br.paulo.tvlauncher.home.CapaCartao
import br.paulo.tvlauncher.image.ImageDisk
import br.paulo.tvlauncher.player.PlayerLogos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * As capas de Filmes piscavam 6 a 8 s depois de abrir (Sala, 23/12/2026, v513035): a grade refaz os cards com os mesmos
 * filmes, o card já tem outro tamanho, e a capa que estava na tela era apagada antes de a nova ficar pronta.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CapaSemPiscarTest {
    private val a = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val capa = CapaCartao(a, 8f)

    /** O pôster já está no disco: nada de rede no teste. */
    private fun noDisco(url: String) {
        val png = ByteArrayOutputStream().also { Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val dir = File(a.cacheDir, "logos").apply { mkdirs() }
        ImageDisk.file(dir, url).writeBytes(png.toByteArray())
    }

    private fun tamanho(w: Int, h: Int) {
        capa.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        capa.layout(0, 0, w, h)
    }

    private fun naTela() = (capa.drawable as? BitmapDrawable)?.bitmap

    private fun esperar(pronto: () -> Boolean) {
        val fim = System.nanoTime() + 10_000_000_000L
        while (!pronto() && System.nanoTime() < fim) { Thread.sleep(10); ShadowLooper.idleMainLooper() }
    }

    @Test fun mesmoFilmeEmOutroTamanhoFicaNaTelaAteANovaChegar() {
        val url = "http://capas.exemplo/mesmo-filme.png"
        noDisco(url); tamanho(100, 150)
        PlayerLogos.carregar(a, url, capa, lado = 360)
        esperar { naTela() != null }
        assertEquals(100, naTela()?.width)

        tamanho(104, 152)
        PlayerLogos.carregar(a, url, capa, lado = 360)
        assertNotNull("a capa não some enquanto a do tamanho novo não chega", naTela())
        esperar { naTela()?.width == 104 }
        assertEquals("a do tamanho novo entra no lugar", 104, naTela()?.width)
        assertEquals(152, naTela()?.height)
    }

    @Test fun outroFilmeNoMesmoCardNaoMostraACapaAntiga() {
        val url = "http://capas.exemplo/filme-a.png"
        noDisco(url); noDisco("http://capas.exemplo/filme-b.png"); tamanho(100, 150)
        PlayerLogos.carregar(a, url, capa, lado = 360)
        esperar { naTela() != null }
        assertNotNull(naTela())

        capa.tag = "http://capas.exemplo/filme-b.png"   // a tela do podcast escreve a tag antes de pedir
        PlayerLogos.carregar(a, "http://capas.exemplo/filme-b.png", capa, lado = 360)
        assertNull("a capa do filme anterior sai na hora", naTela())
        esperar { naTela() != null }
        PlayerLogos.carregar(a, "", capa, lado = 360)
        assertNull("filme sem pôster não herda a capa", naTela())

        // Um ícone posto por cima (CapaOuvir.mostrar) não passa por capa do endereço de antes.
        PlayerLogos.carregar(a, url, capa, lado = 360)
        esperar { naTela() != null }
        tamanho(108, 154)
        capa.setImageBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        PlayerLogos.carregar(a, url, capa, lado = 360)
        assertNull("o ícone sai na hora", naTela())
    }
}
