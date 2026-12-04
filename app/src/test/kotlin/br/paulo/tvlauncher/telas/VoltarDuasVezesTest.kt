package br.paulo.tvlauncher.telas

import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.CruzOnda3
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * "Voltar 2 vezes abre o descanso" (checklist 523, 04/12/2026), sem TV: na HOME de verdade, com o ajuste ligado, dois
 * Voltar em até 0,6 s põem a home no descanso (a que escurece, o padrão); a tecla seguinte acorda. Desligado (padrão)
 * ou com os dois Voltar devagar demais, nada muda.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class VoltarDuasVezesTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { Extras.prefs(app).edit().clear().commit() }

    private fun home(): MainActivity {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        repeat(6) { Thread.sleep(100); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }
        a.cruz?.requestFocus()
        return a
    }

    private fun tecla(a: MainActivity, k: Int) {
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
    }

    /** Dois Voltar com [intervalo] entre eles; depois deixa passar 1 s (o descanso entra 0,6 s depois). */
    private fun voltarDuasVezes(a: MainActivity, intervalo: Duration) {
        tecla(a, KeyEvent.KEYCODE_BACK)
        ShadowLooper.idleMainLooper(intervalo.toMillis(), TimeUnit.MILLISECONDS)
        tecla(a, KeyEvent.KEYCODE_BACK)
        ShadowLooper.idleMainLooper(1000, TimeUnit.MILLISECONDS)
    }

    @Test fun desligadoDeFabricaNaoDescansa() {
        assertFalse(CruzOnda3.voltar2(app))
        val a = home()
        voltarDuasVezes(a, Duration.ofMillis(200))
        assertFalse("descanso sem o ajuste", a.dimmer.ativo)
    }

    @Test fun ligadoDoisVoltarRapidosDescansamEATeclaSeguinteAcorda() {
        Extras.definirNumero(app, CruzOnda3.CHAVE_VOLTAR2, 1)
        val a = home()
        assertFalse(a.dimmer.ativo)
        voltarDuasVezes(a, Duration.ofMillis(200))
        assertTrue("dois Voltar em 0,2 s descansam a home", a.dimmer.ativo)
        tecla(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        assertFalse("a tecla seguinte acorda", a.dimmer.ativo)
    }

    @Test fun doisVoltarDevagarNaoContam() {
        Extras.definirNumero(app, CruzOnda3.CHAVE_VOLTAR2, 1)
        val a = home()
        voltarDuasVezes(a, Duration.ofMillis(900))
        assertEquals("0,9 s entre os dois são dois Voltar soltos", false, a.dimmer.ativo)
    }
}
