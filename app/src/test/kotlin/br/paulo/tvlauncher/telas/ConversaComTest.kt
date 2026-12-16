package br.paulo.tvlauncher.telas

import android.content.Intent
import br.paulo.tvlauncher.settings.Grupo
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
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
 * "Conversa com" nas Configurações (checklist 551; 04/12/2026), sem TV, na tela de verdade: nas abas que têm assuntos
 * ligados (Família, Acesso remoto, Avançado), cada atalho tem nome na tela e no leitor de tela ("Conversa com:
 * Visitas"), e o OK leva ao grupo dele: o cabeçalho do grupo está na aba aberta e o foco fica nela. Na Sala (v484947)
 * apareceu um atalho sem nome; o nome no nó do leitor veio depois (item 593).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class ConversaComTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** Os blocos "Conversa com": um LinearLayout cujo 1º filho é o rótulo e o 2º a fileira de pílulas. */
    private fun blocos(v: View, rotulo: String): List<ViewGroup> {
        val aqui = if (v is ViewGroup && v.childCount == 2 && (v.getChildAt(0) as? TextView)?.text?.toString() == rotulo) listOf(v) else emptyList()
        return aqui + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { blocos(g.getChildAt(it), rotulo) } } ?: emptyList())
    }

    private fun abrir(aba: Int): ConfigLauncherActivity {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, aba)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        // A aba 2 abre o grupo Crianças; as seções de relação ("Visitas") ficam no grupo Visitas, que traz o "Conversa com".
        if (aba == 2 && c.modoGrupos) { c.abrirGrupo(Grupo.VISITAS); ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS) }
        return c
    }

    @Test fun cadaAtalhoTemNomeELevaAoGrupo() {
        PainelArmazem.definirPin(app, "135790")   // a Família só mostra os grupos com o PIN do painel definido
        val rotulo = app.getString(R.string.cfg_related_label)
        var vistos = 0
        // A Casa (4) saiu em 15/12/2026: a seção "Pelo celular" virou linhas que abrem a tela da TV.
        for (aba in listOf(2, TvScreens.CONFIG_TAB_REMOTE, TvScreens.CONFIG_TAB_ADVANCED)) {
            val c = abrir(aba)
            val bs = blocos(c.window.decorView, rotulo)
            assertTrue("aba $aba tem \"Conversa com\"", bs.isNotEmpty())
            // Quantas pílulas há nesta aba (a lista se refaz a cada clique: conta antes).
            val total = bs.sumOf { (it.getChildAt(1) as ViewGroup).childCount }
            for (i in 0 until total) {
                val c2 = abrir(aba)
                val pilulas = blocos(c2.window.decorView, rotulo).flatMap { b -> (b.getChildAt(1) as ViewGroup).let { f -> (0 until f.childCount).map(f::getChildAt) } }
                val p = pilulas[i]
                val nome = textos(p).joinToString(" ") { it.text.toString() }.trim()
                assertTrue("aba $aba, atalho $i: nome na tela", nome.isNotEmpty())
                val lido = p.contentDescription?.toString().orEmpty()
                assertTrue("aba $aba, atalho $i: o leitor diz \"$rotulo: …\" ($lido)", lido.startsWith(rotulo.trimEnd(':')) && lido.length > rotulo.length + 1)
                assertTrue("aba $aba, atalho \"$nome\": focável", p.isFocusable)
                val grupo = nome.substringBefore(" · ")
                p.performClick()
                ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
                val cabecalho = textos(c2.window.decorView).firstOrNull { it.text.toString() == grupo }
                assertNotNull("aba $aba, \"$nome\": o grupo \"$grupo\" está na aba aberta (${c2.abaMontada})", cabecalho)
                val foco = c2.currentFocus
                assertNotNull("aba $aba, \"$nome\": o foco fica na tela", foco)
                if (" · " !in nome) assertEquals("atalho da mesma aba não troca de aba", aba, c2.abaMontada)
                vistos++
                c2.finish()
            }
            c.finish()
        }
        assertTrue("viu os atalhos ($vistos)", vistos >= 4)
    }
}
