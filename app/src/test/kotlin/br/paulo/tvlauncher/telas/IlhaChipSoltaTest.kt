package br.paulo.tvlauncher.telas

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.home.recolherChips
import br.paulo.tvlauncher.home.restaurarChips
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.lang.ref.WeakReference

/**
 * Os chips recolhidos da gaveta da Ilha não seguram a tela na memória (24/12/2026): o que cada chip era ficava num
 * WeakHashMap<chip, guardado> global, e o guardado segura os textos do chip. HOME refeita com a gaveta aberta = HOME presa.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class IlhaChipSoltaTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    private fun chip(txt: String) = LinearLayout(ctx).apply {
        isFocusable = true
        addView(View(ctx), LinearLayout.LayoutParams(18, 18))
        addView(TextView(ctx).apply { text = txt })
    }

    private fun gavetaRecolhida(): WeakReference<View> {
        val g = FrameLayout(ctx); val a = chip("7:00"); val b = chip("Timer 3 min")
        g.addView(a); g.addView(b)
        recolherChips(g, a)
        assertEquals(View.GONE, b.getChildAt(1).visibility)
        return WeakReference(g)
    }

    @Test fun gavetaAbertaNaoPrendeATela() {
        val solta = gavetaRecolhida()
        repeat(40) { if (solta.get() != null) { System.gc(); System.runFinalization(); Thread.sleep(50) } }
        assertNull("a gaveta com chips recolhidos ficou presa na memória", solta.get())
    }

    @Test fun recolherERestaurarDevolveOChip() {
        val g = FrameLayout(ctx); val a = chip("7:00"); val b = chip("Timer 3 min")
        b.setPaddingRelative(5, 0, 7, 0); b.minimumWidth = 11
        g.addView(a); g.addView(b)
        recolherChips(g, a); recolherChips(g, a)   // duas vezes: o guardado é o de antes, não o já recolhido
        restaurarChips(g)
        assertEquals(View.VISIBLE, b.getChildAt(1).visibility)
        assertEquals(listOf(5, 7, 11), listOf(b.paddingStart, b.paddingEnd, b.minimumWidth))
    }
}
