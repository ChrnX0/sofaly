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

    /** Uma barra com 6 cards (3 do Sofaly, que se mexem, e 3 de app), mundo 0, card 0 em foco. */
    private fun barra(): StripLayer {
        val strip = StripLayer(tela)
        tela.setContentView(strip, android.view.ViewGroup.LayoutParams(1920, 1080))
        val itens = (0 until 6).map { i ->
            if (i % 2 == 0) HomeCruz.Item("sofaly:$i", "Item $i", "", IconeCruz(IconeCruz.Tipo.TV, IconeCruz.Estilo.LINHA), abrir = {})
            else HomeCruz.Item("app:x.$i", "App $i", "", android.graphics.drawable.ColorDrawable(0xFF336699.toInt()), abrir = {})
        }
        val cat = HomeCruz.Categoria(CruzLogica.Categoria.entries.first(), "Assistir", android.graphics.drawable.ColorDrawable(0), itens)
        strip.mostrar(listOf(cat), 0, 0, focada = true, animar = false, direcao = 0)
        return strip
    }

    @Test fun camadaNosCardsMenosNoFoco() {
        val antes = barra().cardsVisiveis()
        assertTrue("sem a redução, nenhum card tem camada", antes.all { it.layerType == View.LAYER_TYPE_NONE })
        HomeDrawDebug.comando(null, "camada_cards")
        val cards = barra().cardsVisiveis()
        assertTrue("há cards à vista", cards.size > 1)
        assertEquals("o card em foco fica sem camada", View.LAYER_TYPE_NONE, cards[0].layerType)
        assertTrue("os outros ganham camada de hardware", cards.drop(1).all { it.layerType == View.LAYER_TYPE_HARDWARE })
    }

    @Test fun iconesParados() {
        HomeDrawDebug.comando(null, "icones_parados")
        val strip = barra()
        fun icones(v: View): List<IconeCruz> = when {
            v is ImageView -> listOfNotNull(v.drawable as? IconeCruz)
            v is android.view.ViewGroup -> (0 until v.childCount).flatMap { icones(v.getChildAt(it)) }
            else -> emptyList()
        }
        assertFalse("o ícone do mundo não é o animado", (strip.linhaDoMundo() as android.view.ViewGroup).let { l ->
            (0 until l.childCount).any { ((l.getChildAt(it) as? ImageView)?.drawable is WorldMotion) } })
        assertTrue("os ícones dos cards existem", icones(strip).isNotEmpty())
        assertTrue("nenhum ícone de card anima", icones(strip).none { it.animando })
    }
}
