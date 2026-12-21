package br.paulo.tvlauncher

import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.home.WindowListeners
import br.paulo.tvlauncher.home.listenWhileAttached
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

    /**
     * Quem põe ouvinte direto num ViewTreeObserver volta a segurar a tela velha (recreate() preserva a janela): no :app só por
     * WindowListeners; nos módulos por listenWhileAttached, ou uma vez por janela sem a Activity dentro. Linhas permitidas
     * por arquivo, cada uma com o motivo (caça de 04/12/2026).
     */
    private val permitidos = mapOf(
        "Moldura.kt" to 2,   // legenda Tocando agora (põe no attach, tira no detach) e o pré-desenho de uma vez que se tira sozinho
        "VozFoco.kt" to 1,   // uma vez por janela (etiqueta voice_focus_listener), com o contexto do app
        "FontChoice.kt" to 1,   // uma vez por janela (etiqueta font_choice_listener), com o contexto do app
    )

    @Test fun ninguemPoeOuvinteDiretoNoObservador() {
        val achados = CodeSource.roots.flatMap { r -> r.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }
            .associate { f -> f.name to f.readLines().count { "viewTreeObserver.addOn" in it } }.filterValues { it > 0 }
        assertEquals("use ouvintesJanela (WindowListeners) ou View.listenWhileAttached; exceção nova vai na lista com o motivo",
            permitidos, achados)
    }

    @Test fun ouvintesDeUmaVezPorJanelaNaoGuardamAActivity() {
        assertTrue(CodeSource.file("FontChoice.kt").readText().contains("trocar(app, raiz)"))
        assertTrue(CodeSource.file("VozFoco.kt").readText().contains("Extras.ligado(app, Extras.Chave.LER_FOCO)"))
    }

    @Test fun listenWhileAttachedTiraAoSairDaJanela() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val raiz = LinearLayout(a)
        a.setContentView(raiz)
        val v = View(a)
        var layout = 0
        v.listenWhileAttached(layout = { layout++ })
        raiz.addView(v)   // entra na janela: passa a ouvir
        val o = a.window.decorView.viewTreeObserver
        o.dispatchOnGlobalLayout()
        assertEquals(1, layout)
        raiz.removeView(v)   // sai da janela: para de ouvir
        o.dispatchOnGlobalLayout()
        assertEquals("ainda preso no observador da janela", 1, layout)
        raiz.addView(v); o.dispatchOnGlobalLayout()
        assertEquals("voltou à janela e não ouviu de novo", 2, layout)
    }

    @Test fun homeSoltaNoOnDestroyEColunasSoEnquantoNaJanela() {
        val home = CodeSource.file("HomeStopDestroy.kt").readText()   // o corpo do onDestroy (08/12/2026)
        assertTrue(home.substringAfter("fun MainActivity.desmontar()").contains("ouvintesJanela.soltar()"))
        val colunas = CodeSource.file("ColumnsScreen.kt").readText()
        assertTrue(colunas.contains("root.listenWhileAttached(focus = ouvinteFoco)"))
    }
}
