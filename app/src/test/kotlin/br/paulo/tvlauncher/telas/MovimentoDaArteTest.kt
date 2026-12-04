package br.paulo.tvlauncher.telas

import android.provider.Settings
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.CruzOnda3
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.home.StripBackground
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
 * "Movimento da arte" (checklist 524, 04/12/2026), sem TV: na HOME de verdade, cada passo com a seta empurra a arte do
 * card em foco 8 dp para o lado oposto e ela volta devagar ao lugar. Desligado, ou com as animações do Android em 0, a
 * arte fica parada.
 *
 * Achado ao escrever este teste: a arte (CapaFoco) só existe com o fundo "Do tema" da barra única. Com a foto de fábrica
 * (Vale), Serra, Noite ou "Com o tempo", a capa fica desligada e o ajuste não faz nada ([comAFotoDeFabricaNaoHaArte]).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class MovimentoDaArteTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() {
        Extras.prefs(app).edit().clear().commit()
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    /** Fundo "Do tema" da barra única: o único em que a arte do card aparece (ver o achado acima). */
    private fun fundoDoTema() = Extras.definirNumero(app, StripBackground.KEY, StripBackground.Choice.THEME.ordinal)

    private fun home(): MainActivity {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        repeat(6) { Thread.sleep(100); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }
        a.cruz!!.requestFocus()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        return a
    }

    /** Aperta ▶ (ou ▼, se ▶ estava na borda) e devolve o deslocamento (x, y) da arte logo depois, em dp. */
    private fun passo(a: MainActivity): Pair<Float, Float> {
        val cruz = a.cruz!!
        val d = app.resources.displayMetrics.density
        for (k in listOf(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN)) {
            val antes = cruz.itemAtual()?.id to cruz.categoriaAtual()?.cat
            cruz.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k))
            val desloc = a.capa.translationX / d to a.capa.translationY / d
            cruz.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
            if ((cruz.itemAtual()?.id to cruz.categoriaAtual()?.cat) != antes) return desloc
        }
        throw AssertionError("nem ▶ nem ▼ andaram na cruz")
    }

    @Test fun ligadoDeFabricaAArteAndaAoContrarioEVolta() {
        assertTrue(CruzOnda3.ligado(app, CruzOnda3.CHAVE_PARALAXE))
        fundoDoTema()
        val a = home()
        assertFalse("com o fundo do tema a arte existe", a.capa.desligada)
        val (x, y) = passo(a)
        assertNotEquals("a arte se mexeu", 0f to 0f, x to y)
        assertTrue("8 dp para o lado oposto: ($x, $y)", (x == -CruzOnda3.PARALAXE_DP && y == 0f) || (x == 0f && y == -CruzOnda3.PARALAXE_DP))
        ShadowLooper.idleMainLooper(CruzOnda3.PARALAXE_MS + 200, TimeUnit.MILLISECONDS)
        assertEquals("volta ao lugar", 0f to 0f, a.capa.translationX to a.capa.translationY)
    }

    @Test fun desligadoAArteFicaParada() {
        Extras.definirNumero(app, CruzOnda3.CHAVE_PARALAXE, 0)
        fundoDoTema()
        val a = home()
        assertEquals(0f to 0f, passo(a))
    }

    @Test fun animacoesDoAndroidEmZeroAArteFicaParada() {
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        fundoDoTema()
        val a = home()
        assertEquals(0f to 0f, passo(a))
    }

    /** O jeito de fábrica (foto Vale atrás da barra): sem arte, o ajuste ligado não move nada. Fixa o achado de 04/12. */
    @Test fun comAFotoDeFabricaNaoHaArte() {
        val a = home()
        assertTrue("foto Vale: capa desligada", a.capa.desligada)
        assertEquals(0f to 0f, passo(a))
    }
}
