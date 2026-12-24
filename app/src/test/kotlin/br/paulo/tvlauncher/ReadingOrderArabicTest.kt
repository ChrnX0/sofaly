package br.paulo.tvlauncher

import android.app.Activity
import android.view.KeyEvent
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.settings.Manual
import br.paulo.tvlauncher.ScreenTestKit.press
import br.paulo.tvlauncher.ScreenTestKit.texts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.util.Calendar

/** No árabe a tela corre da direita para a esquerda: "próximo" é a ◀ e o trilho das seções fica à direita (24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "ar-ldrtl-w960dp-h540dp-land-television-xhdpi")
class ReadingOrderArabicTest {
    @Before fun semToque() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)

    @Test fun ajudaAvancaComAEsquerda() {
        val a = Robolectric.buildActivity(AjudaActivity::class.java).setup().get()
        val topicos = Manual.topicos(BuildConfig.PLAY)
        fun titulo(i: Int) = AjudaActivity.texto(a, topicos[i], Manual.Parte.TITULO)
        assertTrue(titulo(0) in texts(a.window.decorView))
        press(a, KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue("a ◀ não foi para o 2º assunto: ${texts(a.window.decorView).take(3)}", titulo(1) in texts(a.window.decorView))
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(titulo(0) in texts(a.window.decorView))
    }

    @Test fun calendarioAvancaComAEsquerda() {
        val a = Robolectric.buildActivity(CalendarioActivity::class.java).setup().get()
        val mes = CalendarioActivity::class.java.getDeclaredField("mes").apply { isAccessible = true }.get(a) as Calendar
        val proximo = (mes.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
        a.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(proximo.get(Calendar.YEAR) * 12 + proximo.get(Calendar.MONTH), mes.get(Calendar.YEAR) * 12 + mes.get(Calendar.MONTH))
    }

    /** Da última linha de uma seção comprida, ▶ volta ao item da seção no trilho; ◀ (lado vazio) não pula para ele. */
    @Test fun trilhoFicaADireita() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val t = ColumnsScreen(a, "Título")
        val linhas = List(2) { s -> t.section("Seção $s").let { c -> List(5) { i -> Estilo.linhaOpcao(a, "Linha $s.$i").also { c.addView(it) } } } }
        a.setContentView(t.root)
        t.start()
        ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        val trilho = ScreenTestKit.clickable(t.root, "Seção 0")
        val ultima = linhas[0].last()
        ultima.requestFocus()
        assertSame("▶ não voltou ao trilho", trilho, ultima.focusSearch(View.FOCUS_RIGHT))
        assertNotSame("◀ pulou para o trilho, que está do outro lado", trilho, ultima.focusSearch(View.FOCUS_LEFT))
        assertSame("◀ no trilho entra na seção", linhas[0].first(), trilho.focusSearch(View.FOCUS_LEFT))
    }
}
