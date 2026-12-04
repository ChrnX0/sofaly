package br.paulo.tvlauncher.home

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * As reduções candidatas da HOME (EXTRAS home_pecas --es reduzir, 03/12/2026): cada uma mexe só no que promete, e passar
 * de novo não muda nada (o aplicar roda antes de cada quadro; mexer de novo pediria outro quadro, sem fim).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class HomeDrawReductionsTest {
    private val tela = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val d = tela.resources.displayMetrics.density

    @After fun voltar() { HomeDrawDebug.comando(null, null) }

    /** Um card como o do StripLayer: placa com recorte, banner de corte central escondido e um texto com sombra forte. */
    private fun card(): Triple<FrameLayout, ImageView, TextView> {
        val raiz = FrameLayout(tela).apply { clipToOutline = true; elevation = 4f * d }
        val banner = ImageView(tela).apply { scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE }
        val nome = TextView(tela).apply { setShadowLayer(10f * d, 0f, 1f * d, 0x8C000000.toInt()) }
        raiz.addView(banner); raiz.addView(nome)
        return Triple(raiz, banner, nome)
    }

    @Test fun semNadaLigadoNaoMexe() {
        val (raiz, _, nome) = card()
        HomeDrawDebug.aplicar(raiz)
        assertTrue(raiz.clipToOutline)
        assertEquals(4f * d, raiz.elevation, 0.01f)
        assertEquals(10f * d, nome.shadowRadius, 0.01f)
    }

    @Test fun recorteSoComBanner() {
        HomeDrawDebug.comando(null, "recorte_banner")
        val (raiz, banner, _) = card()
        val pista = FrameLayout(tela).apply { clipToOutline = true; addView(View(tela)) }   // a barra de progresso: fica
        raiz.addView(pista)
        HomeDrawDebug.aplicar(raiz)
        assertFalse("sem banner à mostra o card não recorta", raiz.clipToOutline)
        assertTrue("o que não é card (barra de progresso) segue recortado", pista.clipToOutline)
        banner.visibility = View.VISIBLE
        HomeDrawDebug.aplicar(raiz)
        assertTrue("com banner o recorte volta", raiz.clipToOutline)
    }

    @Test fun sombraSoNoFoco() {
        HomeDrawDebug.comando(null, "sombra_foco")
        val (raiz, _, _) = card()
        val foco = View(tela).apply { elevation = 10f * d }
        val anel = View(tela).apply { elevation = 14f * d }
        val grupo = FrameLayout(tela).apply { addView(raiz); addView(foco); addView(anel) }
        HomeDrawDebug.aplicar(grupo)
        assertEquals(0f, raiz.elevation, 0.01f)
        assertEquals(10f * d, foco.elevation, 0.01f)
        assertEquals(14f * d, anel.elevation, 0.01f)
    }

    @Test fun sombraDeTextoLeve() {
        HomeDrawDebug.comando(null, "sombra_texto_leve")
        val (raiz, _, nome) = card()
        val semSombra = TextView(tela)
        raiz.addView(semSombra)
        HomeDrawDebug.aplicar(raiz)
        assertEquals(3f * d, nome.shadowRadius, 0.01f)
        assertEquals("mesma cor e deslocamento", 0x8C000000.toInt(), nome.shadowColor)
        assertEquals(1f * d, nome.shadowDy, 0.01f)
        assertEquals("texto sem sombra continua sem", 0f, semSombra.shadowRadius, 0.01f)
    }
}
