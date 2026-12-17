package br.paulo.tvlauncher.telas

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppsEscolhaActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertNotNull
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
 * Foco em AppsEscolhaActivity com lista vazia (CicloDeVidaTelaTest vermelho no PR #2287, 17/12/2026):
 * quando a carga em segundo plano termina DEPOIS do primeiro quadro (`setup()`), `coluna` só tinha
 * "Carregando…" (não focável) e o foco inicial da janela já tinha passado. Com lista vazia no `MODO_OCULTOS`,
 * `montar(emptyList())` acrescenta "Ajustar no celular" (focável) mas `linhas` está vazia, então nada pedia
 * foco e a tela ficava sem foco — e acordar (pause/stop/restart/start/resume) não recuperava.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class AppsEscolhaFocoTelaTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun temTexto(v: android.view.View, alvo: String): Boolean = when (v) {
        is android.widget.TextView -> v.text?.toString() == alvo
        is android.view.ViewGroup -> (0 until v.childCount).any { temTexto(v.getChildAt(it), alvo) }
        else -> false
    }

    @Test fun listaVaziaDepoisDoPrimeiroQuadroFocaAjustarNoCelularEMantemAoAcordar() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        val c = Robolectric.buildActivity(
            AppsEscolhaActivity::class.java,
            Intent(app, AppsEscolhaActivity::class.java).putExtra(AppsEscolhaActivity.EXTRA_MODO, AppsEscolhaActivity.MODO_OCULTOS),
        ).setup()
        val a = c.get()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)

        // Simula o estado exato em que `Fundo.rodar("apps-escolha")` termina depois do 1º quadro (sem foco ainda):
        // chama `montar(emptyList())` com a tela já visível.
        a.window.decorView.clearFocus()
        val montar = AppsEscolhaActivity::class.java.getDeclaredMethod("montar", List::class.java)
        montar.isAccessible = true
        montar.invoke(a, emptyList<Pair<String, String>>())
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)

        val ajustarTexto = app.getString(R.string.cfg_no_celular)
        assertTrue(
            "linha Ajustar no celular deve existir e estar visível",
            a.window.decorView.getFocusables(android.view.View.FOCUS_DOWN).any { it.isShown && temTexto(it, ajustarTexto) },
        )
        val foco = a.window.decorView.findFocus()
        assertNotNull("com lista vazia, Ajustar no celular deve receber o foco ao montar", foco)
        assertTrue("foco deve cair em Ajustar no celular", temTexto(foco!!, ajustarTexto))

        // Dormir e acordar (como CicloDeVidaTelaTest): foco continua vivo.
        repeat(2) { vez ->
            c.pause().stop()
            ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
            c.restart().start().resume()
            ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
            assertNotNull("foco deve continuar presente depois de acordar (${vez + 1}ª vez)", a.window.decorView.findFocus())
        }

        // Se o foco sumir enquanto dormia, onResume recupera no 1º item disponível.
        c.pause().stop()
        a.window.decorView.clearFocus()
        c.restart().start().resume()
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        val focoVolta = a.window.decorView.findFocus()
        assertNotNull("onResume deve recuperar foco quando a tela acorda sem foco", focoVolta)
        assertTrue("foco recuperado deve cair em Ajustar no celular", temTexto(focoVolta!!, ajustarTexto))
        a.finish()
    }
}
