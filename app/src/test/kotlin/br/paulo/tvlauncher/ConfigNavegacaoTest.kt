package br.paulo.tvlauncher

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.family.UsoTv
import br.paulo.tvlauncher.home.ScreenStyle
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.PortasConfig
import br.paulo.tvlauncher.settings.itemDoMenu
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
 * Caça r31 (03/12/2026): o caminho do foco nas Configurações, com a tela de verdade (Robolectric).
 *  - "Conversa com" que leva a um grupo de outra aba fica nessa aba (antes o foco caía no menu e a aba de antes voltava);
 *  - aberta pela busca da TV, ◀ nos resultados chega ao "Buscar" do menu (antes ele estava escondido e a tela prendia);
 *  - tela guiada + modo Simples: as duas primeiras opções também recolhem (antes ficavam 7 linhas em vez de 5);
 *  - VOLTAR segurado sobe um nível só (a repetição da tecla pulava o menu e caía nas portas).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
// FocoRealShadow: o currentFocus de verdade (sem ele o Robolectric devolve sempre null e as teclas não acham o foco).
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi", shadows = [br.paulo.tvlauncher.telas.FocoRealShadow::class])
class ConfigNavegacaoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
    }

    private fun abrir(intent: Intent): ConfigLauncherActivity {
        val a = Robolectric.buildActivity(ConfigLauncherActivity::class.java, intent).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return a
    }

    private fun naAba(aba: Int) = Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, aba)

    private fun todas(v: View, saida: MutableList<View> = ArrayList()): List<View> {
        saida += v
        if (v is ViewGroup) for (i in 0 until v.childCount) todas(v.getChildAt(i), saida)
        return saida
    }

    private fun textos(a: ConfigLauncherActivity) = todas(a.window.decorView).filterIsInstance<TextView>()

    private fun tecla(a: ConfigLauncherActivity, codigo: Int, repeticao: Int = 0) {
        val t = SystemClock.uptimeMillis()
        a.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, codigo, repeticao))
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
    }

    @Test fun conversaComOutraAbaFicaNela() {
        ScreenStyle.set(app, ScreenStyle.GLASS)   // menu à esquerda (fora do painel)
        // Acesso remoto: "Claude pela internet" conversa com as Confirmações do Avançado (aba 8). 15/12/2026: a seção
        // "Pelo celular" saiu da Casa (o celular é só atalho em cada linha), e com ela o par Casa ↔ Painel no navegador.
        val a = abrir(naAba(5))
        val inicio = app.getString(R.string.cl_sec_confirmacoes) + " · "
        val rotulo = textos(a).firstOrNull { it.text.startsWith(inicio) }
        assertNotNull("a pílula \"$inicio…\" devia estar no Acesso remoto", rotulo)
        val pilula = rotulo!!.parent as View
        pilula.requestFocus()
        pilula.performClick()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        assertEquals("aba atual depois do salto", 8, a.abaAtual)
        assertEquals("aba desenhada depois do salto", 8, a.abaMontada)
        a.finish()
    }

    @Test fun buscaDaTvVoltaAoMenu() {
        ScreenStyle.set(app, ScreenStyle.GLASS)
        val intent = Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_BUSCA, "tela")
        val a = abrir(intent)
        val buscar = textos(a).first { it.text.startsWith("⌕") && it.isFocusable }   // o item do menu (a pílula das portas não tem foco próprio)
        assertEquals("o \"Buscar\" do menu tem de estar à vista", View.VISIBLE, buscar.visibility)
        tecla(a, KeyEvent.KEYCODE_DPAD_DOWN)   // da caixa para o 1º resultado
        val resultado = a.currentFocus
        assertTrue("o foco devia estar num resultado", resultado != null && resultado !is android.widget.EditText && resultado !== buscar)
        tecla(a, KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue("◀ no resultado devia levar ao \"Buscar\" (foco em ${a.currentFocus})", buscar.hasFocus())
        a.finish()
    }

    @Test fun guiadoNoSimplesRecolheDesdeAPrimeiraOpcao() {
        ScreenStyle.set(app, ScreenStyle.GUIDED)
        UsoTv.escolher(app, UsoTv.SIMPLES)
        val a = abrir(naAba(3))   // Tela e energia: bem mais que 5 opções
        val mais = textos(a).firstOrNull { it.text == app.getString(R.string.cfg3_mais_ajustes) }
        assertNotNull("a aba Energia no Simples devia ter \"Mais ajustes\"", mais)
        // Sobe até o filho direto do conteúdo (o conteúdo é o filho da rolagem) e conta as opções à vista antes dele.
        var linhaMais: View = mais!!
        while ((linhaMais.parent as View).parent !is android.widget.ScrollView) linhaMais = linhaMais.parent as View
        val conteudo = linhaMais.parent as ViewGroup
        val antes = (0 until conteudo.indexOfChild(linhaMais)).map { conteudo.getChildAt(it) }
            .filter { it.visibility == View.VISIBLE && todas(it).any { v -> v.isFocusable } }
        assertTrue("no Simples ficam até ${PortasConfig.LINHAS_SIMPLES} opções antes de \"Mais ajustes\" (ficaram ${antes.size})",
            antes.size <= PortasConfig.LINHAS_SIMPLES)
        a.finish()
    }

    @Test fun voltarSeguradoSobeUmNivelSo() {
        ScreenStyle.set(app, ScreenStyle.GLASS)
        val a = abrir(naAba(1))
        tecla(a, KeyEvent.KEYCODE_DPAD_RIGHT)   // do menu para as opções
        val foco = a.currentFocus
        assertTrue("o foco devia estar nas opções", foco != null && a.itensMenu.none { it === foco })
        tecla(a, KeyEvent.KEYCODE_BACK)          // 1ª descida: volta ao menu
        assertTrue("o 1º VOLTAR leva ao menu", a.itemDoMenu(a.abaAtual)!!.hasFocus())
        tecla(a, KeyEvent.KEYCODE_BACK, repeticao = 1)   // a tecla continua apertada
        assertTrue("a repetição do VOLTAR não pode ir para as portas", a.itemDoMenu(a.abaAtual)!!.isShown && a.itemDoMenu(a.abaAtual)!!.hasFocus())
        a.finish()
    }
}
