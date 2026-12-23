package br.paulo.tvlauncher.home

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import java.time.Duration

/**
 * Com uma janela por cima (menu do OK longo, caixa, painel), a HOME não pede quadros (Sala, 23/12/2026): o ícone do mundo e
 * a descrição que rola faziam a tela inteira ser redesenhada atrás do menu e ele perdia até 36% dos quadros. Ao fechar, tudo volta.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class HomeCoveredTest {
    private val act = Robolectric.buildActivity(Activity::class.java).setup()

    // O relógio dos quadros anda com o do teste: sem isto o Robolectric não avança as animações no tempo certo.
    @Before fun relogio() { ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(16)) }
    @After fun solta() { ShadowChoreographer.setPaused(false) }

    /** Quadro a quadro: um salto só não faz as animações andarem. */
    private fun avancar(ms: Long) { var t = 0L; while (t < ms) { ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(16)); t += 16 } }

    private fun strip(sub: String): StripLayer {
        val s = StripLayer(act.get())
        act.get().setContentView(s, ViewGroup.LayoutParams(1920, 1080))
        val itens = listOf(HomeCruz.Item("app:a", "Podcasts", sub, ColorDrawable(0), abrir = {}))
        avancar(64)
        s.mostrar(listOf(HomeCruz.Categoria(CruzLogica.Categoria.OUVIR, "Ouvir", ColorDrawable(0), itens)), 0, 0, focada = true, animar = false, direcao = 0)
        avancar(64)
        return s
    }

    private fun icone(v: View): WorldMotion? = when (v) {
        is ImageView -> v.drawable as? WorldMotion
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { icone(v.getChildAt(it)) }
        else -> null
    }

    private fun foco(tem: Boolean) { act.windowFocusChanged(tem); avancar(64) }

    @Test fun iconeDoMundoParaComJanelaPorCimaEVolta() {
        val s = strip("curto"); foco(true)
        assertTrue("na frente, o ícone se mexe", icone(s)!!.isRunning)
        foco(false)
        assertFalse("coberta, o ícone para", icone(s)!!.isRunning)
        foco(true)
        assertTrue("ao fechar a janela, volta", icone(s)!!.isRunning)
    }

    @Test fun mundoRedesenhadoCobertoNaoLigaOIcone() {
        val s = strip("curto"); foco(false)
        val outro = HomeCruz.Categoria(CruzLogica.Categoria.JOGAR, "Jogar", ColorDrawable(0), listOf(HomeCruz.Item("app:b", "Jogo", "", ColorDrawable(0), abrir = {})))
        s.mostrar(listOf(outro), 0, 0, focada = true, animar = false, direcao = 0)
        assertFalse(icone(s)!!.isRunning)
        foco(true)
        assertTrue(icone(s)!!.isRunning)
    }

    @Test fun descricaoPausaNoLugarEContinuaDeOndeEstava() {
        val s = strip("texto comprido que não cabe na linha do mundo ".repeat(60)); foco(true)
        assertTrue("o teste precisa de um texto que não cabe", s.descricao().layout.getLineWidth(0) > s.descricao().width)
        // até começar a andar
        for (i in 0 until 400) { if (s.descricao().scrollX > 0) break; avancar(48) }
        assertTrue("na frente, a descrição anda", s.descricao().scrollX > 0)
        foco(false)
        val onde = s.descricao().scrollX
        avancar(5_000)
        assertEquals("coberta, fica onde estava", onde, s.descricao().scrollX)
        foco(true)
        avancar(1_000)
        assertTrue("ao fechar, continua de onde estava", s.descricao().scrollX > onde)
    }

    @Test fun descricaoQueChegaCobertaSoAndaDepoisDeFechar() {
        val s = strip("texto comprido que não cabe na linha do mundo ".repeat(60)); foco(false)
        avancar(20_000)
        assertEquals(0, s.descricao().scrollX)
        foco(true)
        var andou = false
        for (i in 0 until 400) { avancar(48); if (s.descricao().scrollX > 0) { andou = true; break } }
        assertTrue(andou)
    }

    @Test fun zoomDaCapaPausaEContinua() {
        val c = CapaFoco(act.get()); c.escalaBase = 2f
        act.get().setContentView(FrameLayout(act.get()).apply { addView(c, 600, 400) }); foco(true)
        c.mostrar(Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888), null, movimento = true)
        avancar(2_000)
        assertTrue("na frente, a cena cresce", c.scaleX > 2f)
        foco(false)
        val onde = c.scaleX
        avancar(3_000)
        assertEquals("coberta, para no lugar", onde, c.scaleX, 0f)
        foco(true)
        avancar(2_000)
        assertTrue("ao fechar, continua", c.scaleX > onde)
        foco(false); c.parar()
        assertEquals("parar coberta volta à base", 2f, c.scaleX, 0f)
        foco(true)
        avancar(2_000)
        assertEquals("parada não religa sozinha", 2f, c.scaleX, 0f)
    }
}
