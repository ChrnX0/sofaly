package br.paulo.tvlauncher

import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.ScreenTestKit.clickable
import br.paulo.tvlauncher.ScreenTestKit.press
import br.paulo.tvlauncher.ScreenTestKit.texts
import br.paulo.tvlauncher.ScreenTestKit.waitFor
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import br.paulo.tvlauncher.telas.RedeDeTeste
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** Tela Casa com um Home Assistant de mentira: o ajuste chega à luz mesmo saindo logo, e o erro fica o tempo de ler. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class HomeControlFlowTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val pedidos = CopyOnWriteArrayList<String>()
    @Volatile private var fora = false
    private var instalouChaveiro = false

    @Before fun prepara() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        instalouChaveiro = java.security.Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar()
        assertNull(CasaHA.configurar(app, "http://192.168.0.10:8123", "eyJhbGciOiJIUzI1NiJ9.eyJpc3MiOiJ0ZXN0ZS1kZS10ZWxhcyJ9.c2VtLXNlZ3JlZG8tdGVzdGU"))
        RedeDeTeste.ligar { u ->
            when {
                !u.startsWith("http://192.168.0.10:8123/") -> null
                u.endsWith("/api/states") -> """[{"entity_id":"light.sala","state":"on","attributes":{"friendly_name":"Luz da sala","brightness":128,"supported_color_modes":["brightness"]}}]"""
                u.endsWith("/api/template") -> "[]"
                else -> { pedidos += u; if (fora) throw java.net.ConnectException("fora do ar") else "[]" }
            }
        }
    }

    // O chaveiro vale para o processo inteiro: deixado instalado, os testes de "não consegui ler" passam a ler.
    @After fun limpa() {
        RedeDeTeste.desligar(); CasaHA.esquecer(app)
        if (instalouChaveiro) java.security.Security.removeProvider("AndroidKeyStore")
    }

    private fun abrir(): CasaActivity {
        val a = Robolectric.buildActivity(CasaActivity::class.java).setup().get()
        assertTrue("a luz não apareceu: ${texts(a.window.decorView)}", waitFor { texts(a.window.decorView).any { "Luz da sala" in it } })
        return a
    }

    /** Segura OK na luz, escolhe o brilho com ▶ e já aperta OK para sair, antes dos 350 ms de espera da última tecla. */
    @Test fun okLogoDepoisDeEscolherOBrilhoMandaOBrilho() {
        val a = abrir()
        clickable(a.window.decorView, "Luz da sala").performLongClick()
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))   // solta o OK que abriu o ajuste
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        press(a, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("o brilho escolhido não saiu da TV: $pedidos", waitFor(3_000) { pedidos.any { it.endsWith("/light/turn_on") } })
    }

    /** A luz não obedeceu: a conferida que vem 700 ms depois não pode apagar o motivo da tela. */
    @Test fun oErroDaAcaoFicaNaTela() {
        val a = abrir()
        fora = true
        clickable(a.window.decorView, "Luz da sala").performClick()
        val comeco = app.getString(R.string.casa_erro, "").trim()
        fun erro() = texts(a.window.decorView).any { it.startsWith(comeco) }
        assertTrue("o erro não apareceu: ${texts(a.window.decorView)}", waitFor { erro() })
        repeat(20) { ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS); Thread.sleep(20) }   // 2 s: a conferida já voltou
        assertTrue("o erro sumiu antes de dar para ler: ${texts(a.window.decorView)}", erro())
        repeat(12) { ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS); Thread.sleep(20) }
        assertTrue("passado o prazo, volta o resumo", waitFor { !erro() })
    }
}
