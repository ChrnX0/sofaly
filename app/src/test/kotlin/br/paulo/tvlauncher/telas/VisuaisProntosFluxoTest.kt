package br.paulo.tvlauncher.telas

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.home.HomeLooks
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
 * "Visuais prontos" (checklist 518; 04/12/2026), sem TV, na tela de verdade: Configurações › Tela inicial abre com a fileira
 * dos 5 visuais, o de fábrica marcado "em uso"; OK num visual grava as chaves dele e passa a marca para ele; aparece
 * "Como estava" no começo da fileira, e ele devolve tudo exatamente como era antes do primeiro OK.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class VisuaisProntosFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun abrir(): ConfigLauncherActivity {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, 0)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return c
    }

    /** Os cartões da fileira, pela descrição que o leitor de tela fala (nome, ou "nome, em uso"). */
    private fun cartoes(v: View): List<View> {
        val aqui = if (v.isFocusable && v.isClickable && v.contentDescription != null &&
            (v.parent as? ViewGroup)?.parent?.javaClass?.simpleName == "HorizontalScrollView") listOf(v) else emptyList()
        return aqui + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { cartoes(g.getChildAt(it)) } } ?: emptyList())
    }

    private fun descricoes(c: ConfigLauncherActivity) = cartoes(c.window.decorView).map { it.contentDescription.toString() }

    private fun cartao(c: ConfigLauncherActivity, nome: String): View? =
        cartoes(c.window.decorView).firstOrNull { it.contentDescription.toString().substringBefore(",") == nome }

    @Test fun fileiraAbreComOsCincoEOPadraoEmUso() {
        val c = abrir()
        val d = descricoes(c)
        val em = { s: Int -> app.getString(R.string.hl_em_uso, app.getString(s)) }
        assertEquals("TV nova: os 5 visuais, Sofaly em uso, sem \"Como estava\"",
            listOf(em(R.string.hl_sofaly), app.getString(R.string.hl_night), app.getString(R.string.hl_mountain),
                app.getString(R.string.hl_easy), app.getString(R.string.hl_minimal)), d)
        assertEquals(HomeLooks.Look.SOFALY, HomeLooks.atual(app))
        c.finish()
    }

    @Test fun okAplicaEComoEstavaDevolve() {
        // Uma peça mexida à mão antes: nenhum visual bate, e o "Como estava" precisa devolver essa peça.
        Extras.definirNumero(app, br.paulo.tvlauncher.home.StripHome.KEY_GAP, br.paulo.tvlauncher.home.StripHome.Gap.NORMAL.ordinal)
        val antes = HomeLooks.foto(app)
        assertNull("peça mexida à mão: nenhum visual em uso", HomeLooks.atual(app))
        val c = abrir()
        assertTrue("nenhum cartão marcado em uso: ${descricoes(c)}", descricoes(c).none { it.contains(",") })

        val noite = cartao(c, app.getString(R.string.hl_night))
        assertNotNull(noite)
        noite!!.performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertEquals(HomeLooks.Look.NIGHT, HomeLooks.atual(app))
        for ((k, v) in HomeLooks.Look.NIGHT.valores) assertEquals("chave $k gravada", v, Extras.numero(app, k, Int.MIN_VALUE))
        val d = descricoes(c)
        assertEquals("\"Como estava\" vem primeiro: $d", app.getString(R.string.hl_voltar), d.first())
        assertTrue("Noite marcada em uso: $d", app.getString(R.string.hl_em_uso, app.getString(R.string.hl_night)) in d)
        assertEquals("só um em uso: $d", 1, d.count { it.contains(",") })

        // Um segundo visual não troca a foto: "Como estava" volta ao de ANTES do primeiro OK.
        cartao(c, app.getString(R.string.hl_mountain))!!.performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertEquals(HomeLooks.Look.MOUNTAIN, HomeLooks.atual(app))

        val voltar = cartao(c, app.getString(R.string.hl_voltar))
        assertNotNull("\"Como estava\" depois do segundo visual: ${descricoes(c)}; foco=${c.currentFocus?.let {
            "${it.javaClass.simpleName} ${(it as? android.widget.TextView)?.text ?: it.contentDescription}" }}", voltar)
        voltar!!.performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertEquals("tudo como antes do primeiro OK", antes, HomeLooks.foto(app))
        assertNull(HomeLooks.atual(app))
        assertTrue("\"Como estava\" some depois de usado: ${descricoes(c)}", app.getString(R.string.hl_voltar) !in descricoes(c))
        c.finish()
    }
}
