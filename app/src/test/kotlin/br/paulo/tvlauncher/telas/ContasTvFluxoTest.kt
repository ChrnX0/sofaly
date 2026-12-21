package br.paulo.tvlauncher.telas

import android.content.DialogInterface
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.player.FonteTv
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.resources.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import br.paulo.tvlauncher.CaixaTv
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Configurações › TV e filmes, sem TV (checklist 540 e 541; 04/12/2026), na tela de verdade:
 * - 540 "Conta IPTV ativa": o quadro da conta Xtream mostra o que o servidor respondeu (usuário, vencimento, conexões em
 *   uso e o recado do vendedor); a resposta do servidor é de mentira ([RedeDeTeste]), o resto é o caminho real.
 * - 541 "Gerenciar contas": cada conta tem "Apagar"; Cancelar não mexe em nada; Apagar tira só aquela e a lista se refaz.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class ContasTvFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val servidor = "http://lista.exemplo.invalid:8080"
    private val recado = "Renove até sexta pelo WhatsApp da loja"

    @Before fun preparar() {
        assertFalse("contas de TV ao vivo só existem fora da Play", BuildConfig.PLAY)
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        val vence = System.currentTimeMillis() / 1000 + 200L * 86_400   // daqui a 200 dias: sem alerta
        RedeDeTeste.ligar { url ->
            if (url.startsWith("$servidor/player_api.php")) """{"user_info":{"username":"sala123","auth":1,"status":"Active",
                "exp_date":"$vence","max_connections":"3","active_cons":"1","created_at":"1700000000","is_trial":"0",
                "message":"$recado"},"server_info":{}}""" else null
        }
        PlayerArmazem.adicionar(app, "Lista da Sala", FonteTv.TIPO_XTREAM, servidor, "sala123", "segredo").getOrThrow()
        PlayerArmazem.adicionar(app, "Lista do Quarto", FonteTv.TIPO_M3U, "http://outra.exemplo.invalid/lista.m3u").getOrThrow()
    }

    @After fun limpar() { RedeDeTeste.desligar() }

    private fun esperar(ms: Long) {
        repeat((ms / 100).toInt()) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
    }

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** A linha de Configurações (LinhaCfg, interna do :ui) cujo título é [titulo] e cujo valor é "Apagar". */
    private fun linhaApagar(v: View, titulo: String): View? {
        if (v.javaClass.simpleName == "LinhaCfg") {
            val t = textos(v)
            if (t.firstOrNull() == titulo && app.getString(R.string.cl_apagar) in t) return v
        }
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { linhaApagar(g.getChildAt(it), titulo) } }
    }

    private fun abrir(): ConfigLauncherActivity {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, 1)).setup().get()
        esperar(3000)   // contas lidas fora da thread da tela, e a consulta ao servidor
        return c
    }

    @Test fun quadroDaContaMostraOQueOServidorDisse() {
        val c = abrir()
        val t = textos(c.window.decorView)
        for (esperado in listOf("Lista da Sala", "sala123", recado)) assertTrue("\"$esperado\" no quadro: $t", t.any { it.contains(esperado) })
        assertTrue("conexões: 1 em uso de 3 ($t)", t.any { it.contains("1") && it.contains("3") && !it.contains(":") && it.length < 30 })
        assertTrue("a consulta respondeu (não ficou em \"consultando\"): $t", t.none { it == app.getString(R.string.cl_consultando) })
        c.finish()
    }

    @Test fun apagarTiraSoAquelaConta() {
        val c = abrir()
        assertEquals(2, PlayerArmazem.fontes(app).size)

        // Cancelar não apaga.
        linhaApagar(c.window.decorView, "Lista do Quarto")!!.performClick()
        esperar(500)   // o parental.json é lido fora da thread da tela antes da caixa (#1444)
        var caixa = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        assertTrue(caixa.isShowing)
        caixa.getButton(DialogInterface.BUTTON_NEGATIVE)!!.performClick()
        esperar(500)
        assertEquals(listOf("Lista da Sala", "Lista do Quarto"), PlayerArmazem.fontes(app).map { it.nome })

        // Apagar tira só ela; a lista na tela se refaz sem ela.
        linhaApagar(c.window.decorView, "Lista do Quarto")!!.performClick()
        esperar(500)   // o parental.json é lido fora da thread da tela antes da caixa (#1444)
        caixa = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        caixa.getButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
        esperar(2000)
        assertEquals(listOf("Lista da Sala"), PlayerArmazem.fontes(app).map { it.nome })
        assertEquals("sem a linha da conta apagada", null, linhaApagar(c.window.decorView, "Lista do Quarto"))
        assertNotNull("a outra continua com Apagar", linhaApagar(c.window.decorView, "Lista da Sala"))
        c.finish()
    }
}
