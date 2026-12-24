package br.paulo.tvlauncher

import android.graphics.drawable.GradientDrawable
import android.view.KeyEvent
import android.view.ViewGroup
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/** O painel "Ajuste fino" sai pelo lado em que está e arredonda o lado da tela inicial; em árabe atravessava a tela (24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class FineTuneSideTest {
    @Config(qualifiers = "ar-ldrtl-w960dp-h540dp-land-television-xhdpi")
    @Test fun arabe() = conferir(naDireita = false)

    @Config(qualifiers = "en-ldltr-w960dp-h540dp-land-television-xhdpi")
    @Test fun ingles() = conferir(naDireita = true)

    private fun conferir(naDireita: Boolean) {
        val c = Robolectric.buildActivity(FineTuneActivity::class.java).setup().visible()
        // Fechar de verdade: `FineTuneActivity.aberto` vale para o processo e mudaria os testes da HOME que vêm depois.
        try { conferir(c.get(), naDireita) } finally { c.pause().stop().destroy() }
        assertFalse(FineTuneActivity.aberto)
    }

    private fun conferir(a: FineTuneActivity, naDireita: Boolean) {
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        val painel = ((a.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0) as ViewGroup).getChildAt(0)
        val x = IntArray(2).also { painel.getLocationInWindow(it) }[0]
        assertEquals("lado do painel", naDireita, x > 0)
        val cantos = (painel.background as GradientDrawable).cornerRadii!!
        assertEquals("o canto esquerdo é o da tela inicial", naDireita, cantos[0] > 0f)
        assertEquals("o canto direito é o da tela inicial", !naDireita, cantos[2] > 0f)
        a.onKeyDown(KeyEvent.KEYCODE_BACK, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        assertTrue("sai pelo próprio lado: ${painel.translationX}", if (naDireita) painel.translationX > 0f else painel.translationX < 0f)
    }
}
