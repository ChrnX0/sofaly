package br.paulo.tvlauncher

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.home.ScreenStyle
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.Grupo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
 * Caça a defeitos nas Configurações em 7 grupos (17/12/2026):
 * 1) Buscar um cartão dentro de "Cartões da tela inicial" (recolhido por padrão) não abria os cartões e perdia o foco.
 * 2) Buscar uma linha assíncrona (limpeza do Avançado) no modo grupos zerava `alvoAdiado`, então o foco não ia nela ao chegar.
 * 3) Abrir com `EXTRA_ABA` em outro grupo: se o foco inicial do Android caía no 1º grupo antes do `item.post`, o
 *    `trocarGrupo` agendado trocava o grupo de volta para `TELA_INICIAL`.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi", shadows = [br.paulo.tvlauncher.telas.FocoRealShadow::class])
class ConfigGruposCacaTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        ScreenStyle.set(app, ScreenStyle.GLASS)
    }

    private fun todas(v: View, saida: MutableList<View> = ArrayList()): List<View> {
        saida += v
        if (v is ViewGroup) for (i in 0 until v.childCount) todas(v.getChildAt(i), saida)
        return saida
    }

    private fun chamarIrPara(a: ConfigLauncherActivity, aba: Int, titulo: String) {
        val m = Class.forName("br.paulo.tvlauncher.settings.ConfigSearchKt")
            .getDeclaredMethod("irPara", ConfigLauncherActivity::class.java, Int::class.javaPrimitiveType, String::class.java)
        m.isAccessible = true
        m.invoke(null, a, aba, titulo)
    }

    private fun lerCampo(a: ConfigLauncherActivity, nome: String): Any? =
        ConfigLauncherActivity::class.java.getDeclaredField(nome).apply { isAccessible = true }.get(a)

    @Test fun buscaAbreCartoesRecolhidosEFocaOCartao() {
        val a = Robolectric.buildActivity(ConfigLauncherActivity::class.java, Intent(app, ConfigLauncherActivity::class.java)).setup().get()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertTrue("deve estar no modo de 7 grupos", a.modoGrupos)
        assertEquals("cartões começam recolhidos", false, lerCampo(a, "cartoesAbertos"))

        val tituloPlacar = Extras.titleAndDetail(Extras.label(app, Extras.Chave.CARTAO_PLACAR)).first
        chamarIrPara(a, 0, tituloPlacar)
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)

        val linhaPlacar = todas(a.window.decorView).firstOrNull { it.tag == "extra:CARTAO_PLACAR" }
        assertNotNull("linha do cartão de placar deve existir", linhaPlacar)
        assertEquals("cartões devem abrir ao buscar um cartão recolhido", true, lerCampo(a, "cartoesAbertos"))
        assertEquals("linha do cartão deve ficar visível", View.VISIBLE, linhaPlacar!!.visibility)
        assertEquals("foco deve cair na linha buscada", linhaPlacar, a.window.decorView.findFocus())
        a.finish()
    }

    @Test fun buscaNoModoGruposGuardaAlvoAdiadoQuandoLinhaAindaNaoChegou() {
        val a = Robolectric.buildActivity(ConfigLauncherActivity::class.java, Intent(app, ConfigLauncherActivity::class.java)).setup().get()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertTrue("deve estar no modo de 7 grupos", a.modoGrupos)

        val pendente = "Linha assíncrona ainda não carregada"
        chamarIrPara(a, ConfigLauncherActivity.ABA_AVANCADO, pendente)
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)

        assertEquals("alvoAdiado deve ser preservado para focar quando a carga assíncrona chegar", pendente, lerCampo(a, "alvoAdiado"))
        a.finish()
    }

    @Test fun abrirComExtraAbaNoModoGruposResisteAoFocoInicialNoPrimeiroGrupo() {
        val intent = Intent(app, ConfigLauncherActivity::class.java)
            .putExtra(ConfigLauncherActivity.EXTRA_ABA, ConfigLauncherActivity.ABA_AVANCADO)
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java, intent)
        val a = c.create().start().resume().get()
        assertTrue("deve estar no modo de 7 grupos", a.modoGrupos)

        // Simula o Android entregando foco inicial ao 1º item do menu (TELA_INICIAL) antes de o `item.post` rodar:
        // o ouvinte de foco do 1º grupo agenda `trocarGrupo` em 140 ms.
        a.itensGrupo[Grupo.TELA_INICIAL]!!.requestFocus()
        c.visible()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)

        assertEquals("grupoAtual deve permanecer SISTEMA", Grupo.SISTEMA, lerCampo(a, "grupoAtual"))
        assertEquals("grupoMontado deve permanecer SISTEMA", Grupo.SISTEMA, lerCampo(a, "grupoMontado"))
        a.finish()
    }

    // Sala 22/12: "Mexidos há pouco" mostrava "Arquivos · Tela e energia": no grupo, a linha gravava a 1ª aba do grupo.
    @Test fun mexidosHaPoucoGuardaAAbaDaLinha() {
        val a = Robolectric.buildActivity(ConfigLauncherActivity::class.java, Intent(app, ConfigLauncherActivity::class.java)).setup().get()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertTrue("deve estar no modo de 7 grupos", a.modoGrupos)
        a.abrirGrupo(Grupo.CASA)
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val titulo = a.getString(br.paulo.tvlauncher.resources.R.string.tvp_digital)
        val linha = todas(a.window.decorView).first { v ->
            v.isClickable && v is ViewGroup && todas(v).any { (it as? android.widget.TextView)?.text?.toString() == titulo }
        }
        linha.performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val recente = br.paulo.tvlauncher.settings.BuscaAjustes.ler(
            app.getSharedPreferences("config_busca", 0).getString("recentes", null)).first { it.titulo == titulo }
        assertEquals("a aba gravada é a do Acesso remoto, onde a linha nasce", 5, recente.aba)
        a.finish()
    }
}
