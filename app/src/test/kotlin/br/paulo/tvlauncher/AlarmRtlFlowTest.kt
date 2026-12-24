package br.paulo.tvlauncher

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.alarm.AlarmScreenLogic
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.home.TimeWheel
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * O editor do despertador em árabe (depuração de 24/12/2026): a tela espelhava e a hora saía "30:06", e ◀ ▶ andavam ao
 * contrário do que se via.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class AlarmRtlFlowTest {
    @Test fun ordemDasZonasSegueATela() {
        assertEquals(listOf(0, 1, 2), AlarmScreenLogic.ordemZonas(rtl = false))
        assertEquals(listOf(1, 0, 2), AlarmScreenLogic.ordemZonas(rtl = true))
    }

    @Config(qualifiers = "ar-ldrtl-w960dp-h540dp-land-television-xhdpi")
    @Test fun arabe() = editar(KeyEvent.KEYCODE_DPAD_RIGHT)

    @Config(qualifiers = "en-ldltr-w960dp-h540dp-land-television-xhdpi")
    @Test fun ingles() = editar(KeyEvent.KEYCODE_DPAD_RIGHT)

    /** Nas duas direções a hora fica à esquerda dos minutos e ▶ leva da hora para o minuto. */
    private fun editar(paraOMinuto: Int) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val app = RuntimeEnvironment.getApplication()
        Despertador.listar(app).forEach { Despertador.apagar(app, it.id) }
        Despertador.salvar(app, Despertador.Alarme(0, 6, 30, 0b0111110, "", true))
        val a = Robolectric.buildActivity(AlarmesActivity::class.java).setup().visible().get()
        fun tecla(k: Int) {
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        }
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        tecla(KeyEvent.KEYCODE_DPAD_CENTER)   // abre o editor do 06:30, com a hora em foco
        val rodas = ArrayList<TimeWheel>()
        fun andar(v: View) { if (v is TimeWheel) rodas += v; if (v is ViewGroup) for (i in 0 until v.childCount) andar(v.getChildAt(i)) }
        andar(a.window.decorView)
        assertEquals(2, rodas.size)
        fun x(v: View) = IntArray(2).also { v.getLocationInWindow(it) }[0]
        assertTrue("a hora à esquerda dos minutos: ${rodas.map { x(it) }}", x(rodas[0]) < x(rodas[1]))
        tecla(paraOMinuto)
        tecla(KeyEvent.KEYCODE_DPAD_UP)       // muda o minuto, não a hora
        @Suppress("DEPRECATION") a.onBackPressed()
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        val salvo = Despertador.listar(app).single()
        assertEquals(6, salvo.hora)
        assertTrue("minuto ${salvo.minuto}", salvo.minuto != 30)
    }
}
