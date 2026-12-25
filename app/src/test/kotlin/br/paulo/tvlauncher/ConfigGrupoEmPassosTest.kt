package br.paulo.tvlauncher

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.home.ScreenStyle
import br.paulo.tvlauncher.settings.Grupo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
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
import java.util.concurrent.TimeUnit

/**
 * Configurações travando ao trocar de grupo (Sala, v502711, 16/12/2026: 190 a 450 ms por troca). O grupo passa a ser
 * montado uma aba por vez, fora da tela, e o que já foi montado volta sem montar de novo enquanto a pessoa só passeia
 * pelo menu. Aqui a tela de verdade: um passo não troca o conteúdo, as linhas são as mesmas dos dois jeitos, e quem
 * entrou nas opções encontra os grupos montados de novo.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi", shadows = [br.paulo.tvlauncher.telas.FocoRealShadow::class])
class ConfigGrupoEmPassosTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        ScreenStyle.set(app, ScreenStyle.GLASS)
    }

    private fun campo(a: ConfigLauncherActivity, nome: String): Any? =
        ConfigLauncherActivity::class.java.getDeclaredField(nome).apply { isAccessible = true }.get(a)

    private fun conteudo(a: ConfigLauncherActivity) = campo(a, "conteudo") as LinearLayout

    /** O 1º texto de cada linha do conteúdo, na ordem da tela. */
    private fun linhas(a: ConfigLauncherActivity): List<String> {
        fun primeiro(v: View): String? = when (v) {
            is TextView -> v.text.toString().takeIf { it.isNotBlank() }
            is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { primeiro(v.getChildAt(it)) }
            else -> null
        }
        val c = conteudo(a)
        // Só linhas e textos: os lugares que se enchem do fundo (contas, limpeza) chegam em momentos diferentes.
        return (0 until c.childCount).map { c.getChildAt(it) }
            .filter { it is TextView || it.javaClass.simpleName == "LinhaCfg" }.mapNotNull { primeiro(it) }
    }

    private fun esperar(ms: Long = 1500) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    private fun abrir(): ConfigLauncherActivity {
        val a = Robolectric.buildActivity(ConfigLauncherActivity::class.java, Intent(app, ConfigLauncherActivity::class.java)).setup().get()
        esperar()
        assertTrue("deve estar no modo de grupos", a.modoGrupos)
        return a
    }

    private fun focar(a: ConfigLauncherActivity, g: Grupo) { a.itensGrupo[g]!!.requestFocus(); esperar() }

    @Test fun umPassoNaoTrocaOConteudo() {
        val a = abrir()
        focar(a, Grupo.TELA_INICIAL)
        val antes = conteudo(a).getChildAt(0)
        a.itensGrupo[Grupo.SISTEMA]!!.requestFocus()
        (campo(a, "trocarGrupo") as Runnable).run()
        assertSame("um passo só não pode montar o grupo inteiro", antes, conteudo(a).getChildAt(0))
        assertEquals(Grupo.TELA_INICIAL, campo(a, "grupoMontado"))
        esperar()
        assertEquals("os passos seguintes terminam o grupo", Grupo.SISTEMA, campo(a, "grupoMontado"))
        a.finish()
    }

    @Test fun andandoPeloMenuAsLinhasSaoAsMesmas() {
        val a = abrir()
        val direto = Grupo.entries.associateWith { a.abrirGrupo(it); esperar(); linhas(a) }
        // O foco não saiu do 1º item com o abrirGrupo: passa pelo último, senão pedir foco no 1º não avisa ninguém.
        focar(a, Grupo.entries.last())
        for (g in Grupo.entries + Grupo.entries.reversed()) {   // ida monta aos poucos, volta usa os guardados
            focar(a, g)
            assertEquals("grupo na tela", g, campo(a, "grupoMontado"))
            assertEquals("linhas de $g", direto[g], linhas(a))
        }
        a.finish()
    }

    @Test fun voltarAoGrupoReusaEEntrarNasOpcoesEsquece() {
        val a = abrir()
        focar(a, Grupo.SISTEMA)
        focar(a, Grupo.TELA_INICIAL)
        val guardada = conteudo(a).getChildAt(0)
        focar(a, Grupo.SISTEMA)
        focar(a, Grupo.TELA_INICIAL)
        assertSame("só passeando, o grupo volta sem montar de novo", guardada, conteudo(a).getChildAt(0))

        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))   // entra nas opções
        esperar()
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))    // volta ao menu
        focar(a, Grupo.SISTEMA)
        focar(a, Grupo.TELA_INICIAL)
        assertNotSame("depois de entrar nas opções, monta com os valores de agora", guardada, conteudo(a).getChildAt(0))
        a.finish()
    }

    /** Quantas vezes a tarefa do menu precisa rodar até [g] aparecer: uma por aba, uma para os arremates e uma para trocar. */
    private fun passosAteAparecer(a: ConfigLauncherActivity, g: Grupo): Int {
        val tarefa = campo(a, "trocarGrupo") as Runnable
        a.itensGrupo[g]!!.requestFocus()
        var n = 0
        while (campo(a, "grupoMontado") != g) { tarefa.run(); assertTrue("não termina", ++n < 20) }
        return n
    }

    /** Sala, v515535, 25/12/2026: passando rápido, os passos já feitos eram jogados fora e nenhum grupo terminava. */
    @Test fun passarAdianteNoMeioNaoJogaForaOQueJaMontou() {
        val a = abrir()
        focar(a, Grupo.TELA_INICIAL)
        val tarefa = campo(a, "trocarGrupo") as Runnable
        a.itensGrupo[Grupo.SISTEMA]!!.requestFocus()
        tarefa.run(); tarefa.run()   // duas das três abas
        a.itensGrupo[Grupo.FAMILIA]!!.requestFocus()
        tarefa.run()
        assertEquals("falta uma aba, os arremates e a troca", 3, passosAteAparecer(a, Grupo.SISTEMA))
        val retomadas = linhas(a)
        a.abrirGrupo(Grupo.SISTEMA); esperar()
        assertEquals("retomado ou montado de uma vez, as linhas são as mesmas", linhas(a), retomadas)
        a.finish()
    }

    /** Sem entrada HDMI, a aba de Aparência não tem linha de Assistir: montá-la era só espera. */
    @Test fun abaSemLinhaNestaTvNaoEMontada() {
        val a = abrir()
        focar(a, Grupo.TELA_INICIAL)
        assertEquals("Assistir: duas abas, os arremates e a troca", 4, passosAteAparecer(a, Grupo.ASSISTIR))
        a.finish()
    }
}
