package br.paulo.tvlauncher.telas

import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.CruzOnda3
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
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
import java.util.concurrent.TimeUnit

/**
 * "Ocioso depois de" (checklist 520, 04/12/2026), sem TV: é o tempo 1 da espec do Paulo para o descanso (03/12). Na HOME
 * de verdade, parada sem tecla, a cruz e o resto somem sobre o papel de parede quando passa o tempo escolhido (padrão
 * 2 min), não antes; uma tecla volta tudo. Escolhendo 1 min, entra com 1 min.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class OciosoDepoisDeTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { Extras.prefs(app).edit().clear().commit() }

    private fun home(): MainActivity {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        // A hora da última tecla é global (TvIdle) e sobrevive entre testes, mas o relógio do Robolectric volta ao começo
        // a cada teste: um teste anterior que apertou tecla mais tarde no relógio dele deixava a HOME "com tecla no
        // futuro", e ela nunca descansava (CI do #1468, 07/12/2026). Este teste começa sem tecla nenhuma, como a TV parada.
        br.paulo.tvlauncher.TvIdle.lastKeyAt = android.os.SystemClock.elapsedRealtime()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        repeat(6) { Thread.sleep(100); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }
        a.cruz?.requestFocus()
        return a
    }

    /** Deixa a HOME parada por [segundos] (o relógio da tela anda; a home confere a cada 10 s). */
    private fun parada(segundos: Long) = ShadowLooper.idleMainLooper(segundos, TimeUnit.SECONDS)

    private fun descansando(a: MainActivity) = a.dimmer.ativo

    @Test fun padraoDoisMinutosNaoAntes() {
        val a = home()
        parada(100)
        assertFalse("1 min 40 s: ainda não", descansando(a))
        assertTrue(a.cruz!!.isShown)
        parada(40)
        assertTrue("2 min 20 s: descansando", descansando(a))
        assertFalse("a cruz sumiu sobre o papel de parede", a.cruz!!.isShown)
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
        parada(1)
        assertFalse("a tecla acorda", descansando(a))
        assertTrue("a cruz voltou", a.cruz!!.isShown)
    }

    @Test fun escolhendoUmMinutoEntraComUmMinuto() {
        Extras.definirNumero(app, CruzOnda3.CHAVE_AMBIENTE_MIN, 0)   // 1 min (a lista: 1, 2, 5, 10, 30)
        val a = home()
        parada(40)
        assertFalse(descansando(a))
        parada(40)
        assertTrue("1 min 20 s: descansando", descansando(a))
    }

    @Test fun escolhendoCincoMinutosDoisNaoBastam() {
        Extras.definirNumero(app, CruzOnda3.CHAVE_AMBIENTE_MIN, 2)   // 5 min
        val a = home()
        parada(150)
        assertFalse("2 min 30 s com 5 min escolhidos: ainda não", descansando(a))
        parada(170)
        assertTrue("5 min 20 s: descansando", descansando(a))
    }
}
