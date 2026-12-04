package br.paulo.tvlauncher.telas

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AjudaActivity
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * "Ajuda desta aba" (checklist 539, 546, 552, 563, 566, 571, 577; 04/12/2026), sem TV: a última linha das abas Tela inicial,
 * TV e filmes, Família, Casa, Acesso remoto,
 * Tela e energia e Sistema abre a Ajuda já no assunto daquela aba (o mesmo título que a linha promete).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class AjudaDestaAbaTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun achar(v: View, primeiro: String): View? {
        if (v.javaClass.simpleName == "LinhaCfg" && textos(v).firstOrNull() == primeiro) return v
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { achar(g.getChildAt(it), primeiro) } }
    }

    /** Abre a aba [aba], aperta "Ajuda desta aba" e devolve (título prometido na linha, textos da Ajuda aberta). */
    private fun ajudaDaAba(aba: Int): Pair<String, List<String>> {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, aba)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        val linha = achar(c.window.decorView, app.getString(R.string.ajq_linha))
        assertNotNull("aba $aba tem \"Ajuda desta aba\"", linha)
        // O detalhe é "“Título” no manual, com um QR…": o título vem entre aspas.
        val det = textos(linha!!).drop(1).first { it.contains('"') }
        val titulo = det.substringAfter('"').substringBefore('"')
        assertTrue("aba $aba: título no detalhe ($det)", titulo.isNotBlank())
        assertTrue("a linha é focável", linha.isFocusable)
        linha.performClick()
        val pedido = shadowOf(c).nextStartedActivity
        assertEquals(AjudaActivity::class.java.name, pedido?.component?.className)
        val ajuda = Robolectric.buildActivity(AjudaActivity::class.java, pedido).setup().get()
        ShadowLooper.idleMainLooper(1000, TimeUnit.MILLISECONDS)
        val t = textos(ajuda.window.decorView)
        ajuda.finish(); c.finish()
        return titulo to t
    }

    @Test fun cadaAbaAbreAAjudaNoAssuntoDela() {
        assertEquals(false, BuildConfig.PLAY)
        // Tela inicial (0), TV e filmes (1), Família (2), Tela e energia (3), Casa (4), Acesso remoto (5), Sistema (6).
        for (aba in listOf(0, 1, 2, 3, 4, 5, 6)) {
            val (titulo, naAjuda) = ajudaDaAba(aba)
            assertTrue("aba $aba: a Ajuda abriu em \"$titulo\" (textos: ${naAjuda.take(8)})", titulo in naAjuda)
        }
    }

    @Test fun assuntosDiferentesPorAba() {
        val titulos = listOf(0, 2, 3).map { ajudaDaAba(it).first }
        assertEquals("Tela inicial, Família e Tela e energia não caem no mesmo assunto: $titulos", 3, titulos.toSet().size)
    }
}
