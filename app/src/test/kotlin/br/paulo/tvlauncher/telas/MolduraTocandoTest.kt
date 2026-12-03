package br.paulo.tvlauncher.telas

import android.app.Activity
import android.graphics.Rect
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import br.paulo.tvlauncher.home.Moldura
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * "Tocando agora" sob a pílula das telas de lista (02/12/2026): a legenda nunca fica por cima do conteúdo da tela.
 * Confere a conta [Moldura.sobrepoe]: texto no lugar esconde; a ScrollView (focável, tela inteira) e a caixa vazia não.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-mdpi")
class MolduraTocandoTest {
    @Test fun soConteudoDeVerdadeEsconde() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val raiz = FrameLayout(a)
        val rolagem = ScrollView(a).apply { isFocusable = true }
        val caixa = FrameLayout(a)
        val texto = TextView(a).apply { text = "Item" }
        caixa.addView(texto, FrameLayout.LayoutParams(200, 40, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = 300 })
        rolagem.addView(caixa, FrameLayout.LayoutParams(-1, 600))
        raiz.addView(rolagem, FrameLayout.LayoutParams(-1, -1))
        val legenda = TextView(a).apply { text = "♪ Hey Jude" }
        raiz.addView(legenda, FrameLayout.LayoutParams(200, 30, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = 74 })
        a.setContentView(raiz)
        ShadowLooper.idleMainLooper()
        val r = Rect(); assertTrue(legenda.getGlobalVisibleRect(r))
        // Só a ScrollView e a caixa vazia sob a legenda: ela pode aparecer.
        assertFalse(Moldura.sobrepoe(raiz, r, setOf(legenda)))
        // Um texto da tela sobe para o mesmo lugar: ela some.
        (texto.layoutParams as FrameLayout.LayoutParams).topMargin = 70; texto.requestLayout()
        ShadowLooper.idleMainLooper()
        assertTrue(Moldura.sobrepoe(raiz, r, setOf(legenda)))
        // Texto escondido não conta.
        texto.visibility = android.view.View.INVISIBLE
        assertFalse(Moldura.sobrepoe(raiz, r, setOf(legenda)))
    }
}
