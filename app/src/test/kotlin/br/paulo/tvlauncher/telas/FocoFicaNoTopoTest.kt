package br.paulo.tvlauncher.telas

import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.atualizarCruz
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
 * Refazer a barra da HOME (o tique de 1 min e a chegada do clima chamam [atualizarCruz]) não tira o foco de quem está no
 * topo (caça 02/12/2026). O "senão, foco na barra" de [atualizarCruz] só vale quando ninguém tem o foco; com o
 * `currentFocus` do Robolectric sempre null ([FocoRealShadow]) ele roubava o foco do Perfil a cada tique.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class FocoFicaNoTopoTest {
    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    @Test fun refazerACruzNaoTiraOFocoDoTopo() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(RuntimeEnvironment.getApplication(), false)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        esperar(1500)
        val ate = System.currentTimeMillis() + 8000
        while (a.focoInicialNaTv && System.currentTimeMillis() < ate) { Thread.sleep(50); esperar(50) }
        val trocas = ArrayList<String>()
        fun nome(v: View?) = v?.let { "${it.javaClass.simpleName}:${it.contentDescription}" } ?: "null"
        a.window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { velho, novo ->
            val quem = Throwable().stackTrace.filter { it.className.startsWith("br.paulo.tvlauncher") && !it.className.contains(".telas.") }
                .take(5).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
            trocas += "${nome(velho)} -> ${nome(novo)} [$quem]"
        }
        val perfil = a.bolinhaPerfil!!
        assertTrue("perfil não pegou o foco", perfil.requestFocus())
        esperar(100)
        val log = ArrayList<String>()
        repeat(3) { i ->
            a.cruz?.silencioso = true
            try { a.atualizarCruz() } finally { a.cruz?.silencioso = false }
            log += "volta $i: foco=${nome(a.currentFocus)} perfilFocado=${perfil.isFocused} naJanela=${perfil.isAttachedToWindow}"
            esperar(200)
            log += "volta $i depois: foco=${nome(a.currentFocus)} perfilFocado=${perfil.isFocused}"
        }
        println("FOCOTOPO\n" + log.joinToString("\n") + "\n" + trocas.joinToString("\n"))
        assertTrue("o foco saiu do Perfil:\n" + log.joinToString("\n") + "\n" + trocas.joinToString("\n"), perfil.isFocused)
    }
}
