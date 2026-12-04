package br.paulo.tvlauncher.telas

import android.content.Intent
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.screensaver.SleepingHome
import br.paulo.tvlauncher.screensaver.SleepingLook
import br.paulo.tvlauncher.settings.SettingsHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Configurações › Tela e energia, bloco "Descanso de tela", sem TV (checklist 193, 195, 196 e 197; 04/12/2026):
 * - o modo "Quando a TV fica parada na home" troca as linhas: escurecendo mostra "Começar depois de" e esconde
 *   "Protetor de tela" e "Fundo do protetor"; Descanso de tela faz o contrário (e a escolha fica gravada);
 * - 193 Protetor de tela: mostra o tempo do sistema (SCREEN_OFF_TIMEOUT); sem Device Owner o OK não grava e a linha diz
 *   por quê (o tempo não muda);
 * - 195 Rodar a faixa: OK passa por 15 s → 30 s → 1 min → Desligado → 15 s, gravando cada um;
 * - 196 Fundo do protetor: OK abre a lista, a escolha grava e vira o valor da linha;
 * - 197 Vidro atrás da faixa: chave liga e desliga, e o leitor diz o estado;
 * - rodar e vidro só valem para o descanso Clássico: com outro jeito da ilha (o padrão AC2) as duas somem.
 * Com Device Owner o Android grava pelo DevicePolicyManager.setSystemSetting, que o Robolectric não tem: esse caminho fica na TV.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class ConfigTelaEnergiaFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
    }

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun linha(v: View, titulo: String): View? {
        if (v.javaClass.simpleName == "LinhaCfg" && textos(v).firstOrNull() == titulo) return v
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { linha(g.getChildAt(it), titulo) } }
    }

    private fun abrir(): ConfigLauncherActivity {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, 3)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return c
    }

    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)
    private fun ConfigLauncherActivity.l(titulo: Int) = linha(window.decorView, s(titulo))!!

    @Test fun modoTrocaAsLinhasDoDescanso() {
        assertTrue("o padrão é a home escurecendo", SettingsHost.homeDims(app))
        val c = abrir()
        val modo = c.l(R.string.sh_modo)
        assertTrue(textos(modo).contains(s(R.string.sh_modo_escurecer)))
        assertEquals(View.VISIBLE, c.l(R.string.ds_comecar).visibility)
        assertEquals(View.GONE, c.l(R.string.cl_protetor).visibility)
        assertEquals(View.GONE, c.l(R.string.sh_fundo).visibility)

        modo.performClick()
        assertFalse("gravou o descanso de tela", SettingsHost.homeDims(app))
        assertTrue(textos(modo).contains(s(R.string.sh_modo_descanso)))
        assertEquals(View.GONE, c.l(R.string.ds_comecar).visibility)
        assertEquals(View.VISIBLE, c.l(R.string.cl_protetor).visibility)
        assertEquals(View.VISIBLE, c.l(R.string.sh_fundo).visibility)
        c.finish()

        // Reabrir mostra o que ficou gravado.
        val c2 = abrir()
        assertTrue(textos(c2.l(R.string.sh_modo)).contains(s(R.string.sh_modo_descanso)))
        assertEquals(View.VISIBLE, c2.l(R.string.cl_protetor).visibility)
        c2.l(R.string.sh_modo).performClick()
        assertTrue(SettingsHost.homeDims(app))
        assertEquals(View.GONE, c2.l(R.string.cl_protetor).visibility)
        c2.finish()
    }

    @Test fun protetorMostraOTempoDoSistemaESemDonoNaoGrava() {
        SettingsHost.setHomeDims(app, false)
        Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 300_000)
        val c = abrir()
        val l = c.l(R.string.cl_protetor)
        assertTrue("mostra 5 min: ${textos(l)}", textos(l).contains(s(R.string.cfg_min, 5)))
        l.performClick()
        assertTrue("diz por que não gravou: ${textos(l)}", textos(l).contains(s(R.string.cfg_nao_gravou_do)))
        assertEquals("o tempo não mudou", 300_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))
        assertTrue(textos(l).contains(s(R.string.cfg_min, 5)))
        c.finish()

        Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, Int.MAX_VALUE)
        val c2 = abrir()
        assertTrue(textos(c2.l(R.string.cl_protetor)).contains(s(R.string.cfg_nunca)))
        c2.finish()
    }

    @Test fun rodarAFaixaPassaPelasOpcoesEGrava() {
        SleepingLook.set(app, SleepingLook.KEY_ISLAND, SleepingLook.Island.CLASSIC.name)
        val c = abrir()
        val l = c.l(R.string.sh_rodar)
        assertEquals(View.VISIBLE, l.visibility)
        assertTrue(textos(l).contains(s(R.string.sh_rodar_s, 15)))
        val esperado = listOf(30 to s(R.string.sh_rodar_s, 30), 60 to s(R.string.sh_rodar_min),
            0 to s(R.string.sh_rodar_desl), 15 to s(R.string.sh_rodar_s, 15))
        for ((sg, rotulo) in esperado) {
            l.performClick()
            assertEquals(sg, SleepingHome.rotateSeconds(app))
            assertTrue("$rotulo em ${textos(l)}", textos(l).contains(rotulo))
        }
        c.finish()
    }

    @Test fun fundoDoProtetorAbreAListaEGravaAEscolha() {
        SettingsHost.setHomeDims(app, false)
        val c = abrir()
        val l = c.l(R.string.sh_fundo)
        assertTrue(textos(l).contains(s(R.string.sh_fundo_home)))
        l.performClick()
        val d = ShadowDialog.getLatestDialog()
        assertTrue("a lista abriu", d != null && d.isShowing)
        val raiz = d!!.window!!.decorView
        val opcoes = textos(raiz)
        assertTrue(opcoes.toString(), opcoes.contains(s(R.string.sh_fundo_home)) && opcoes.contains(s(R.string.sh_fundo_fotos)))
        fun item(v: View, t: String): View? {
            if (v is TextView && v.text.toString() == t) {
                var p: View? = v
                while (p != null && !p.isClickable) p = p.parent as? View
                return p
            }
            return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { item(g.getChildAt(it), t) } }
        }
        item(raiz, s(R.string.sh_fundo_fotos))!!.performClick()
        ShadowLooper.idleMainLooper()
        assertFalse("a lista fechou", d.isShowing)
        assertEquals(SleepingHome.BG_PHOTOS, SleepingHome.background(app))
        assertTrue(textos(l).contains(s(R.string.sh_fundo_fotos)))
        c.finish()
    }

    @Test fun vidroLigaEDesligaComOLeitorDizendo() {
        SleepingLook.set(app, SleepingLook.KEY_ISLAND, SleepingLook.Island.CLASSIC.name)
        val c = abrir()
        val titulo = s(R.string.sh_vidro)
        val l = c.l(R.string.sh_vidro)
        assertEquals("$titulo: ${s(R.string.cl_desligado)}", l.contentDescription)
        l.performClick()
        assertTrue(SleepingHome.glass(app))
        assertEquals("$titulo: ${s(R.string.cl_ligado)}", l.contentDescription)
        l.performClick()
        assertFalse(SleepingHome.glass(app))
        assertEquals("$titulo: ${s(R.string.cl_desligado)}", l.contentDescription)
        c.finish()
    }

    @Test fun rodarEVidroSoAparecemNoDescansoClassico() {
        assertEquals(SleepingLook.Island.CARD_BESIDE, SleepingLook.island(app))
        val c = abrir()
        assertEquals(View.GONE, c.l(R.string.sh_rodar).visibility)
        assertEquals(View.GONE, c.l(R.string.sh_vidro).visibility)
        c.finish()
        SleepingLook.set(app, SleepingLook.KEY_ISLAND, SleepingLook.Island.CLASSIC.name)
        val c2 = abrir()
        assertEquals(View.VISIBLE, c2.l(R.string.sh_rodar).visibility)
        assertEquals(View.VISIBLE, c2.l(R.string.sh_vidro).visibility)
        c2.finish()
    }
}
