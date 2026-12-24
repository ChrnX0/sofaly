package br.paulo.tvlauncher.settings

import android.content.DialogInterface
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.player.Idioma
import br.paulo.tvlauncher.LembretesTv
import br.paulo.tvlauncher.home.ScreenStyle
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.player.IdiomaPlayer
import br.paulo.tvlauncher.player.PlayerArmazem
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Linhas das Configurações de ponta a ponta (rodada de depuração, 24/12/2026): o que a pessoa escolhe é gravado mesmo
 * saindo logo, o OK troca o valor gravado (não um suposto), o foco volta para a mesma linha e o "Desfazer" da busca
 * não passa de uma visita para a outra.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi", shadows = [br.paulo.tvlauncher.telas.FocoRealShadow::class])
class ConfigRowsFlowTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val solta = CountDownLatch(1)

    @Before fun preparar() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        ScreenStyle.set(app, ScreenStyle.GLASS)
    }

    @After fun soltar() = solta.countDown()

    private fun abrir(intent: Intent.() -> Unit): ActivityController<ConfigLauncherActivity> {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java, Intent(app, ConfigLauncherActivity::class.java).apply(intent)).setup()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return c
    }

    private fun todas(v: View, saida: MutableList<View> = ArrayList()): List<View> {
        saida += v
        if (v is ViewGroup) for (i in 0 until v.childCount) todas(v.getChildAt(i), saida)
        return saida
    }

    // O que é interno do módulo :ui (linhas, filas e abas) é alcançado por reflexão, pelo começo do nome.
    private fun chama(alvo: Any?, dono: Class<*>, nome: String, vararg args: Any?): Any? =
        dono.methods.first { (it.name == nome || it.name.startsWith("$nome$")) && it.parameterCount == args.size }.invoke(alvo, *args)
    private fun fila(a: ConfigLauncherActivity, nome: String) = chama(a, a.javaClass, nome) as java.util.concurrent.ExecutorService
    private fun recarregar(a: ConfigLauncherActivity) { chama(a, a.javaClass, "recarregarAba") }
    private fun chave(v: View?): String? = v?.takeIf { it.javaClass.simpleName == "LinhaCfg" }?.let { chama(it, it.javaClass, "getChaveUso") as String? }

    private fun linha(raiz: View, titulo: String): View? = todas(raiz).firstOrNull { chave(it) == "opcao:$titulo" }
    private fun linha(a: ConfigLauncherActivity, titulo: String) = linha(a.window.decorView, titulo)

    /** Espera [ok] valer, girando a tela (as filas de fundo são threads de verdade). */
    private fun espera(ok: () -> Boolean): Boolean {
        val ate = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < ate) { ShadowLooper.idleMainLooper(); if (ok()) return true; Thread.sleep(20) }
        return ok()
    }

    /** Uma consulta de rede que não volta segura a fila `trabalho`; a pessoa grava e sai na hora. */
    @Test fun sairLogoDepoisDeGravarNaoPerdeAMudanca() {
        val c = abrir {}
        val a = c.get()
        fila(a, "getTrabalho").execute { runCatching { solta.await(30, TimeUnit.SECONDS) } }
        chama(null, Class.forName("br.paulo.tvlauncher.settings.ConfigOnTvDialogsKt"), "timeNaTv", a)
        val caixa = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        todas(caixa.window!!.decorView).filterIsInstance<EditText>().first().setText("Palmeiras")
        caixa.getButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
        c.pause().stop().destroy()
        assertTrue("a palavra não foi gravada", espera { LembretesTv.palavras(app) == listOf("Palmeiras") })
    }

    /** O CEP é procurado na internet: sair das Configurações durante a busca não joga fora o que foi digitado. */
    @Test fun sairDuranteABuscaDoCepNaoPerdeOEndereco() {
        br.paulo.tvlauncher.weather.LocalClima.limpar(app)
        br.paulo.tvlauncher.telas.RedeDeTeste.ligar { url ->
            if ("viacep.com.br" in url) """{"cep":"01001-000","bairro":"Sé","localidade":"São Paulo","uf":"SP"}""" else null
        }
        try {
            val c = abrir {}
            val a = c.get()
            fila(a, "getTrabalho").execute { runCatching { solta.await(30, TimeUnit.SECONDS) } }
            val aba = android.widget.LinearLayout(a)
            chama(null, Class.forName("br.paulo.tvlauncher.settings.ConfigAppearanceTabKt"), "abaAparencia", a, aba)
            linha(aba, a.getString(R.string.cl_end_clima))!!.performClick()
            val caixa = ShadowDialog.getLatestDialog() as CaixaTv.Janela
            todas(caixa.window!!.decorView).filterIsInstance<EditText>().first().setText("01001000")
            caixa.getButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
            c.pause().stop().destroy()
            assertTrue("o endereço não foi gravado", espera { br.paulo.tvlauncher.weather.LocalClima.ler(app)?.cep == "01001000" })
        } finally {
            br.paulo.tvlauncher.telas.RedeDeTeste.desligar()
            br.paulo.tvlauncher.weather.LocalClima.limpar(app)
        }
    }

    /** OK antes de a leitura chegar: quem tinha "original" gravado passa a "dublado", não fica no mesmo valor. */
    @Test fun okNoAudioTrocaOValorGravado() {
        IdiomaPlayer.definirPadrao(app, Idioma.Pref.ORIGINAL)
        IdiomaPlayer.definirSurdos(app, true)
        val a = Robolectric.buildActivity(ConfigLauncherActivity::class.java, Intent(app, ConfigLauncherActivity::class.java)).setup().get()
        fila(a, "getLeitura").execute { runCatching { solta.await(30, TimeUnit.SECONDS) } }
        val c = android.widget.LinearLayout(a)
        chama(null, Class.forName("br.paulo.tvlauncher.settings.ConfigAccountTabKt"), "abaContaResto", a, c)
        fun da(id: Int) = linha(c, a.getString(id))!!
        da(R.string.idioma_titulo).performClick()
        da(R.string.elv_sdh_titulo).performClick()
        solta.countDown()
        assertTrue("o áudio não trocou", espera { IdiomaPlayer.prefs(app).padrao == Idioma.Pref.DUBLADO })
        assertTrue("a legenda para surdos não desligou", espera { !IdiomaPlayer.prefs(app).surdos })
        val certo = a.getString(R.string.idioma_dublado)
        assertTrue("a linha não mostra o que ficou", espera { todas(da(R.string.idioma_titulo)).any { (it as? TextView)?.text?.startsWith(certo) == true } })
    }

    /** Uma linha nova aparece acima ("Liberar todos"): o foco segue na opção em que a pessoa estava. */
    @Test fun focoVoltaParaAMesmaLinha() {
        PainelArmazem.definirPin(app, "135790")
        val a = abrir { putExtra(ConfigLauncherActivity.EXTRA_ABA, 2) }.get()   // Família
        val nome = a.getString(R.string.cfg_infantil)
        recarregar(a)
        ShadowLooper.idleMainLooper()
        assertTrue("sem a linha do modo infantil", linha(a, nome)?.requestFocus() == true)
        PlayerArmazem.definirParental(app, PlayerArmazem.parental(app).copy(grupos = linkedSetOf("Adultos")))
        recarregar(a)
        ShadowLooper.idleMainLooper()
        assertNotNull(linha(a, a.getString(R.string.cl_liberar_todos)))
        assertEquals("opcao:$nome", chave(a.currentFocus))
    }

    private fun buscar(termo: String) = abrir { putExtra(ConfigLauncherActivity.EXTRA_BUSCA, termo) }

    @Test fun desfazerDaBuscaNaoPassaParaOutraVisita() {
        val nome = app.getString(R.string.si_menor)
        val fazer = app.getString(R.string.si_fazer, nome); val desfazer = app.getString(R.string.si_desfazer, nome)
        val c = buscar("letra menor")
        assertNotNull("sem o pedido", linha(c.get(), fazer))
        linha(c.get(), fazer)!!.performClick()
        assertEquals(90, TamanhoTexto.atual(app))
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)   // a tela se refaz com a letra nova
        chama(null, Class.forName("br.paulo.tvlauncher.settings.ConfigSearchKt"), "mostrarBusca", c.get(), "letra menor")
        assertNotNull("sem o Desfazer na mesma visita", linha(c.get(), desfazer))
        c.pause().stop().destroy()
        val b = buscar("letra menor").get()
        assertNull("Desfazer de uma visita que já acabou", linha(b, desfazer))
        assertNotNull(linha(b, fazer))
    }

    @Test fun pedidoQueNaoMudaNadaNaoAparece() {
        TamanhoTexto.definir(app, 80)
        val a = buscar("letra menor").get()
        assertNull(linha(a, app.getString(R.string.si_fazer, app.getString(R.string.si_menor))))
        assertFalse(SettingsIntents.muda(app, SettingsIntents.Action.TEXT_SMALLER))
        assertTrue(SettingsIntents.muda(app, SettingsIntents.Action.TEXT_BIGGER))
    }
}
