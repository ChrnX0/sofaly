package br.paulo.tvlauncher

import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.home.WindowListeners
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode

/**
 * Retrato da Sala (v485908, 04/12/2026): 6 HOMEs recriadas presas pelo observador da JANELA. recreate() preserva a janela,
 * e cada HOME nova somava 5 ouvintes de foco (+ layout + desenho) nele sem nunca tirar. Aqui: [WindowListeners] tira tudo
 * no soltar(), e nenhum código do :app põe ouvinte direto num ViewTreeObserver.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class WindowListenersTest {
    @Test fun soltarTiraOsTresTiposDoObservadorDaJanela() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        fun linha() = LinearLayout(a).apply { isFocusable = true }
        val um = linha(); val dois = linha()
        a.setContentView(LinearLayout(a).apply { addView(um); addView(dois) })
        var foco = 0; var layout = 0; var desenho = 0
        val ouvintes = WindowListeners { a.window.decorView }
        ouvintes.focus { _, _ -> foco++ }
        ouvintes.layout { layout++ }
        ouvintes.preDraw { desenho++; true }
        assertEquals(3, ouvintes.count)
        val o = a.window.decorView.viewTreeObserver
        assertTrue(um.requestFocus()); assertTrue(dois.requestFocus())
        o.dispatchOnGlobalLayout(); o.dispatchOnPreDraw()
        assertTrue("os ouvintes não ouviram: foco=$foco layout=$layout desenho=$desenho", foco > 0 && layout > 0 && desenho > 0)
        val antes = Triple(foco, layout, desenho)
        ouvintes.soltar()
        assertEquals(0, ouvintes.count)
        assertTrue(um.requestFocus())
        o.dispatchOnGlobalLayout(); o.dispatchOnPreDraw()
        assertEquals("ainda presos no observador da janela", antes, Triple(foco, layout, desenho))
    }

    /** Quem põe ouvinte direto no ViewTreeObserver no :app volta a segurar a HOME velha: só por WindowListeners. */
    @Test fun appNaoPoeOuvinteDiretoNoObservador() {
        val diretos = CodeSource.root.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { f -> f.readLines().any { "viewTreeObserver.addOn" in it } }.map { it.name }.toList()
        assertEquals("use ouvintesJanela (WindowListeners) ou ponha/tire no attach da view", emptyList<String>(), diretos)
    }

    @Test fun homeSoltaNoOnDestroyEColunasSoEnquantoNaJanela() {
        val home = CodeSource.file("MainActivity.kt").readText()
        assertTrue(home.contains("ouvintesJanela.soltar()"))
        val colunas = CodeSource.file("ColumnsScreen.kt").readText()
        assertTrue(colunas.contains("removeOnGlobalFocusChangeListener(ouvinteFoco)") && !colunas.contains("root.viewTreeObserver.addOnGlobalFocusChangeListener { "))
    }
}
