package br.paulo.tvlauncher

import android.content.Intent
import android.os.Bundle
import android.webkit.WebView
import br.paulo.tvlauncher.web.BrowserTabs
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
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Caça a defeitos no Navegador com WebView em segundo plano (#2266/#2267/#2278, 17/12/2026):
 * 1) `onSaveInstanceState` antes dos dois `raiz.post` (`!webPronto()`) perdia as abas/históricos do `savedInstanceState`.
 * 2) `onNewIntent` antes de `webPronto()` quando há `savedInstanceState` descartava o `EXTRA_URL` recebido.
 * 3) `onNewIntent` com URL bloqueada no modo infantil criava uma aba em branco antes de `irPara()` bloquear.
 * 4) `iniciarPagina()` rodando depois de `onPause()` deixava a WebView rodando em segundo plano (sem `web.onPause()`).
 * 5) `procurarVideoNaPagina` em `BrowserClients.kt` não conferia `v !== web` ao receber o retorno do JS.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class BrowserSegundoPlanoCacaTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun webPronto(a: BrowserActivity): Boolean =
        BrowserActivity::class.java.getDeclaredField("web").apply { isAccessible = true }.get(a) != null

    private fun webDe(a: BrowserActivity): WebView =
        BrowserActivity::class.java.getDeclaredField("web").apply { isAccessible = true }.get(a) as WebView

    private fun abasDe(a: BrowserActivity): BrowserTabs.State =
        BrowserActivity::class.java.getDeclaredField("abas").apply { isAccessible = true }.get(a) as BrowserTabs.State

    private fun setCampo(a: BrowserActivity, nome: String, valor: Any?) {
        BrowserActivity::class.java.getDeclaredField(nome).apply { isAccessible = true }.set(a, valor)
    }

    private fun estadoComDuasAbas(): Bundle {
        val t1 = BrowserTabs.start("https://example.com/um")
        val t2 = BrowserTabs.open(t1, "https://example.com/dois")!!
        return Bundle().apply {
            putString("browser_abas", BrowserTabs.toJson(t2))
            putBoolean("browser_infantil", false)
            putBundle("browser_historicos", Bundle())
        }
    }

    @Test fun onSaveInstanceStateAntesDaWebViewPreservaEstadoSalvo() {
        val salvo = estadoComDuasAbas()
        val c = Robolectric.buildActivity(BrowserActivity::class.java, Intent(app, BrowserActivity::class.java))
            .create(salvo).start().resume()
        val a = c.get()
        assertTrue("WebView ainda não deve ter nascido antes dos dois post", !webPronto(a))

        val saida = Bundle()
        c.saveInstanceState(saida)
        assertEquals("abas salvas antes da WebView nascer não podem sumir", salvo.getString("browser_abas"), saida.getString("browser_abas"))
        assertNotNull("bundle de históricos deve ser preservado", saida.getBundle("browser_historicos"))
    }

    @Test fun onNewIntentAntesDaWebViewComEstadoSalvoAbreNovaAba() {
        val salvo = estadoComDuasAbas()
        val c = Robolectric.buildActivity(BrowserActivity::class.java, Intent(app, BrowserActivity::class.java))
            .create(salvo).start().resume()
        val a = c.get()
        assertTrue("WebView ainda não deve ter nascido", !webPronto(a))

        c.newIntent(Intent(app, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL, "https://example.org/noticia"))
        c.visible()
        ShadowLooper.idleMainLooper(1000, TimeUnit.MILLISECONDS)

        assertTrue("WebView deve estar pronta após drenar os post", webPronto(a))
        val abas = abasDe(a)
        assertEquals("deve manter as 2 abas restauradas e abrir a 3ª do onNewIntent", 3, abas.tabs.size)
        assertEquals("aba ativa deve ser o endereço do onNewIntent", "https://example.org/noticia", abas.active.url)
    }

    @Test fun onNewIntentComUrlBloqueadaNoModoInfantilNaoAbreAbaEmBranco() {
        val c = Robolectric.buildActivity(BrowserActivity::class.java, Intent(app, BrowserActivity::class.java))
            .setup()
        ShadowLooper.idleMainLooper(1000, TimeUnit.MILLISECONDS)
        val a = c.get()
        assertTrue("WebView deve estar pronta", webPronto(a))
        val abasAntes = abasDe(a).tabs.size

        setCampo(a, "infantil", true)
        setCampo(a, "infantilDisco", true)
        setCampo(a, "sitesLiberados", setOf("example.com"))
        setCampo(a, "sitesDisco", setOf("example.com"))

        c.newIntent(Intent(app, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL, "https://bloqueado.example.net/video"))
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)

        assertEquals("URL bloqueada no modo infantil não deve criar nova aba", abasAntes, abasDe(a).tabs.size)
    }

    @Test fun iniciarPaginaDepoisDeOnPausePausaAWebView() {
        val c = Robolectric.buildActivity(BrowserActivity::class.java, Intent(app, BrowserActivity::class.java))
            .create().start().resume()
        val a = c.get()
        assertTrue("WebView ainda não nasceu antes dos dois post", !webPronto(a))

        c.pause()
        c.visible()
        ShadowLooper.idleMainLooper(1000, TimeUnit.MILLISECONDS)

        assertTrue("WebView deve ter sido criada ao drenar os post", webPronto(a))
        assertTrue("WebView nascida com a tela já pausada deve ficar pausada", shadowOf(webDe(a)).wasOnPauseCalled())
    }

    @Test fun procurarVideoNaPaginaIgnoraRetornoDeAbaAntiga() {
        val s = CodeSource.file("BrowserClients.kt").readText()
        val fn = s.substringAfter("private fun BrowserActivity.procurarVideoNaPagina(").substringBefore("internal fun BrowserActivity.atualizarBotao(")
        assertTrue("procurarVideoNaPagina precisa ignorar retorno se v !== web", "if (v !== web) return@evaluateJavascript" in fn)
    }
}
