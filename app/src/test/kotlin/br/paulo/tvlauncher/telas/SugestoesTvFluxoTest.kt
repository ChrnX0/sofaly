package br.paulo.tvlauncher.telas

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.AppIdentity
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.observer.LimpezaMedida
import br.paulo.tvlauncher.privilege.Debloat
import br.paulo.tvlauncher.privilege.FactoryBaseline
import br.paulo.tvlauncher.privilege.PareamentoNaTv
import br.paulo.tvlauncher.resources.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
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
 * Configurações › Avançado (a lista do checklist ainda diz Sistema), sem TV (checklist 236, 237, 239 e 240; 04/12/2026),
 * com o Device Owner do Robolectric
 * (ShadowDevicePolicyManager guarda de verdade quem está oculto):
 * - 237 Mostrar todos de volta: a limpeza ocultou TalkBack e Google TV (filmes); a linha aparece, OK mostra os dois de
 *   volta, diz quantos e some ao recarregar;
 * - 239 Desfazer a restauração: "Como estava antes" restaurou (2 apps voltaram); "Desfazer a restauração" esconde os
 *   dois de novo, diz quantos, e só vale uma vez; um app que o Android recusa ocultar aparece como "não deu";
 * - 236 Medir antes e depois: 1º OK guarda o antes (memória livre), 2º OK mede o depois e escreve a diferença;
 * - 240 Parear sem PC: sem a acessibilidade a linha diz que ela falta; com ela, OK abre as Opções do desenvolvedor e põe
 *   o teclado do launcher por cima (a janela com os dígitos).
 * O tempo de abrir os 3 apps mais usados precisa do shell (am start -W): fica na TV.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class SugestoesTvFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val talkback = "com.google.android.marvin.talkback"
    private val filmes = "com.google.android.videos"

    /** Um serviço de acessibilidade qualquer, só para dar contexto às janelas do pareamento. */
    class ServicoDeTeste : AccessibilityService() {
        override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
        override fun onInterrupt() {}
    }

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        listOf(talkback, filmes).forEach { instalar(it) }
    }

    @After fun limpar() {
        TvAccessibility.source = null
        PareamentoNaTv.fechar(app)
    }

    private fun instalar(p: String) = shadowOf(app.packageManager).installPackage(PackageInfo().apply {
        packageName = p
        applicationInfo = ApplicationInfo().apply { packageName = p; flags = ApplicationInfo.FLAG_INSTALLED; enabled = true }
    })

    private val dpm get() = app.getSystemService(DevicePolicyManager::class.java)
    private fun virarDono() = shadowOf(dpm).setDeviceOwner(AppIdentity.admin(app))

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun linha(v: View, titulo: String): View? {
        if (v.javaClass.simpleName == "LinhaCfg" && textos(v).firstOrNull() == titulo) return v
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { linha(g.getChildAt(it), titulo) } }
    }

    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)

    /** As linhas da limpeza e do plano montam fora da thread da tela: espera a condição, rodando a fila da tela. */
    private fun esperar(oQue: String, cond: () -> Boolean) {
        val ate = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < ate) {
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
            if (cond()) return
            Thread.sleep(50)
        }
        throw AssertionError("não chegou: $oQue")
    }

    private fun abrirAvancado(): ConfigLauncherActivity {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, 8)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return c
    }

    @Test fun mostrarTodosDeVolta() {
        virarDono()
        assertTrue(Debloat.definir(app, talkback, true))
        assertTrue(Debloat.definir(app, filmes, true))
        assertTrue(TvOwner.isHidden(app, talkback) && TvOwner.isHidden(app, filmes))
        assertEquals(setOf(talkback, filmes), Debloat.ocultosPorAqui(app))

        val c = abrirAvancado()
        val l = linha(c.window.decorView, s(R.string.cl_mostrar_todos))!!
        l.performClick()
        esperar("Apps de volta: 2") { textos(l).contains(s(R.string.cl_apps_de_volta, 2)) }
        assertFalse(TvOwner.isHidden(app, talkback))
        assertFalse(TvOwner.isHidden(app, filmes))
        assertTrue(Debloat.ocultosPorAqui(app).isEmpty())
        c.finish()

        val c2 = abrirAvancado()
        assertNull("nada oculto: a linha some", linha(c2.window.decorView, s(R.string.cl_mostrar_todos)))
        c2.finish()
    }

    @Test fun desfazerARestauracaoEscondeDeNovoUmaVez() {
        virarDono()
        // A 1ª limpeza tira a foto de como a TV estava (nada oculto) e oculta os dois.
        assertTrue(Debloat.definir(app, talkback, true))
        assertTrue(Debloat.definir(app, filmes, true))
        assertNotNull(FactoryBaseline.foto(app))
        assertFalse(FactoryBaseline.podeDesfazerRestauracao(app))

        // "Como a TV estava antes da Sofaly": OK pede confirmação, 2º OK restaura.
        val c = abrirAvancado()
        val antes = linha(c.window.decorView, s(R.string.fb_titulo))!!
        esperar("o plano") { !textos(antes).contains(s(R.string.fb_conferindo)) }
        antes.performClick(); antes.performClick()
        esperar("Pronto: 2 voltaram") { textos(antes).contains(s(R.string.fb_feito, 2, 0)) }
        assertFalse(TvOwner.isHidden(app, talkback) || TvOwner.isHidden(app, filmes))
        assertTrue(FactoryBaseline.podeDesfazerRestauracao(app))
        c.finish()

        // O Android recusa ocultar um deles (ex.: app que o sistema protege): conta como "não deu".
        shadowOf(dpm).failSetApplicationHiddenFor(listOf(filmes))
        val c2 = abrirAvancado()
        val volta = linha(c2.window.decorView, s(R.string.fb_desfazer))!!
        volta.performClick()
        esperar("Pronto: 1 voltou, 1 não deu") { textos(volta).contains(s(R.string.fb_feito, 1, 1)) }
        assertTrue("escondeu de novo", TvOwner.isHidden(app, talkback))
        assertFalse(TvOwner.isHidden(app, filmes))
        assertFalse("só uma vez", FactoryBaseline.podeDesfazerRestauracao(app))
        c2.finish()

        val c3 = abrirAvancado()
        assertNull(linha(c3.window.decorView, s(R.string.fb_desfazer)))
        c3.finish()
    }

    @Test fun medirAntesEDepois() {
        val am = app.getSystemService(ActivityManager::class.java)
        fun livre(mb: Long) = shadowOf(am).setMemoryInfo(ActivityManager.MemoryInfo().apply { availMem = mb * 1_048_576 })
        livre(500)
        val c = abrirAvancado()
        esperar("a linha de medir") { linha(c.window.decorView, s(R.string.elv_lp_titulo)) != null }
        val l = linha(c.window.decorView, s(R.string.elv_lp_titulo))!!
        assertTrue(textos(l).contains(s(R.string.elv_lp_det_antes)))
        l.performClick()
        esperar("o antes guardado") { textos(l).contains(s(R.string.elv_lp_det_depois)) }
        assertEquals(500L, LimpezaMedida.antes(app)!!.livreMb)

        // Limpou: 180 MB a mais livres. O 2º OK mede o depois e diz a diferença.
        livre(680)
        l.performClick()
        esperar("a frase do depois") { textos(l).contains(s(R.string.elv_lp_mais_livre, 180)) }
        assertEquals(s(R.string.elv_lp_mais_livre, 180), LimpezaMedida.ultimaFrase(app))
        c.finish()

        // Reabrir mostra a última frase.
        val c2 = abrirAvancado()
        esperar("a frase guardada") {
            linha(c2.window.decorView, s(R.string.elv_lp_titulo))?.let { textos(it).contains(s(R.string.elv_lp_mais_livre, 180)) } == true
        }
        c2.finish()
    }

    @Test fun parearSemPcPedeAcessibilidadeEAbreOTeclado() {
        val c = abrirAvancado()
        val l = linha(c.window.decorView, s(R.string.cfg_parear))!!
        assertTrue(textos(l).contains(s(R.string.cfg_acess_off)))
        l.performClick()
        assertNull("sem acessibilidade não abre nada", shadowOf(app).nextStartedActivity)
        c.finish()

        val svc = Robolectric.buildService(ServicoDeTeste::class.java).create().get()
        TvAccessibility.source = { svc }
        val c2 = abrirAvancado()
        val l2 = linha(c2.window.decorView, s(R.string.cfg_parear))!!
        assertTrue(textos(l2).contains(s(R.string.cfg_parear_det)))
        l2.performClick()
        val aberta = generateSequence { shadowOf(app).nextStartedActivity }.firstOrNull { it.action == Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS }
        assertNotNull("abriu as Opções do desenvolvedor", aberta)
        val janela = PareamentoNaTv::class.java.getDeclaredField("janela").apply { isAccessible = true }.get(PareamentoNaTv) as View?
        assertNotNull("o teclado do launcher ficou por cima", janela)
        val t = textos(janela!!)
        assertTrue(t.toString(), (0..9).all { d -> t.contains(d.toString()) })
        assertTrue(t.contains(s(R.string.pn_codigo, "______")))
        c2.finish()
    }
}
