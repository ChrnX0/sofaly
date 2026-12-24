package br.paulo.onetv.celular.fluxos

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.http.SslCertificate
import android.net.http.SslError
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.TestSslErrorHandler
import android.webkit.TestWebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.TextView
import br.paulo.onetv.celular.ChaveAparelho
import br.paulo.onetv.celular.ControleActivity
import br.paulo.onetv.celular.ForaDeCasa
import br.paulo.onetv.celular.PainelActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.Tvs
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.cert.X509Certificate
import java.util.Date
import javax.security.auth.x500.X500Principal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import org.robolectric.shadows.ShadowToast

/**
 * Checklist do app do celular, item 406 (painel completo no celular), de ponta a ponta (03/12/2026): o link "Painel
 * completo" do controle, o PainelActivity de verdade falando com uma TV de mentira ([TvFalsa], https com o certificado
 * fixado), a volta sem PIN pela chave de aparelho, e o WebViewClient do painel chamado como o WebView chamaria
 * (certificado, links de fora, TV que não responde) e os botões de volume.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class FullPanelTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)
    private var tvFalsa: TvFalsa? = null
    private val base = "https://127.0.0.1:8444/"
    private val chave = "c3".repeat(32)

    @After fun parar() { TvFalsa.drenar(); tvFalsa?.parar() }

    // ------------------------------------------------------------------ ajudas

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun comTexto(a: Activity, t: String): TextView =
        textos(a.window.decorView).firstOrNull { it.text.toString() == t } ?: error("sem \"$t\": ${textos(a.window.decorView).map { it.text }}")

    private fun <T : View> acharNa(v: View, tipo: Class<T>): T? = when {
        tipo.isInstance(v) -> tipo.cast(v)
        v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { acharNa(v.getChildAt(it), tipo) }
        else -> null
    }

    /** A TV salva pelo QR, no https da TvFalsa (ou num fp qualquer, quando não há TV no ar). */
    private fun salvar(id: String, fp: String = tvFalsa!!.fp, ts: String = ""): Pareamento.Tv =
        Pareamento.Tv("TV", "127.0.0.1", fp, ts, id, "").also { Tvs.guardar(app, it) }

    /** A mesma Intent que o "Painel completo" do controle manda. */
    private fun intentDoPainel(tv: Pareamento.Tv) = Intent(app, PainelActivity::class.java)
        .putExtra(PainelActivity.EXTRA_IP, tv.ip).putExtra(PainelActivity.EXTRA_CHAVE, Pareamento.chave(tv))

    /** Abre o painel e espera a página começar a carregar (depois da conversa de fundo com a TV). */
    private fun abrirPainel(i: Intent): Pair<PainelActivity, WebView> {
        val p = Robolectric.buildActivity(PainelActivity::class.java, i).setup().get()
        val web = acharNa(p.window.decorView, WebView::class.java)!!
        assertTrue("o painel não carregou", TvFalsa.esperar(10_000) { shadowOf(web).lastLoadedUrl != null })
        return p to web
    }

    private fun pedido(url: String, principal: Boolean = true) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame() = principal
        override fun isRedirect() = false
        override fun hasGesture() = true
        override fun getMethod() = "GET"
        override fun getRequestHeaders(): Map<String, String> = emptyMap()
    }

    /** Um certificado que não é o da TV (outro aparelho no mesmo IP). */
    private fun outroCertificado(): X509Certificate {
        val par = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        @Suppress("DEPRECATION")
        return org.bouncycastle.x509.X509V3CertificateGenerator().apply {
            setSerialNumber(BigInteger.ONE)
            setIssuerDN(X500Principal("CN=tv")); setSubjectDN(X500Principal("CN=tv"))
            setNotBefore(Date(System.currentTimeMillis() - 60_000)); setNotAfter(Date(System.currentTimeMillis() + 86_400_000))
            setPublicKey(par.public); setSignatureAlgorithm("SHA256WithRSAEncryption")
        }.generate(par.private)
    }

    /** Fechar a tela (recriação por tema, Voltar) fecha a janela do PIN de fora de casa: ela não fica vazando. */
    @Test fun closingTheScreenClosesTheOutsideDialog() {
        tvFalsa = TvFalsa().also { it.responder("/api/estado", """{"logado":true}""") }
        val tv = salvar("c0c0c00c")
        val ctl = Robolectric.buildActivity(ControleActivity::class.java,
            Intent(app, ControleActivity::class.java).putExtra(ControleActivity.EXTRA_CHAVE, Pareamento.chave(tv))).setup()
        TvFalsa.drenar()
        val d = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertTrue("a janela do PIN devia estar aberta", d != null && d.isShowing)
        ctl.pause().stop().destroy()
        assertFalse("a janela devia fechar com a tela", d!!.isShowing)
    }

    // ------------------------------------------------------------------ 406: abrir pelo controle

    /** "Painel completo" no controle abre o painel desta TV, que carrega o https fixado com o cookie da sessão. */
    @Test fun fullPanelFromRemote() {
        val falsa = TvFalsa().also { tvFalsa = it }
        falsa.responder("/api/estado", """{"logado":true,"aparelho":"Sala","visual":"tiles"}""")
        val tv = salvar("c0c0c001")
        CookieManager.getInstance().setCookie(base, "painel_sessao=abc")
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val c = Robolectric.buildActivity(ControleActivity::class.java,
            Intent(app, ControleActivity::class.java).putExtra(ControleActivity.EXTRA_CHAVE, Pareamento.chave(tv))).setup().get()
        val link = comTexto(c, s(R.string.cel_painel_completo))
        assertTrue(link.isClickable)
        link.performClick()
        val i = shadowOf(c).nextStartedActivity ?: error("o painel não abriu")
        assertEquals(PainelActivity::class.java.name, i.component?.className)
        assertEquals("127.0.0.1", i.getStringExtra(PainelActivity.EXTRA_IP))
        assertEquals("id:c0c0c001", i.getStringExtra(PainelActivity.EXTRA_CHAVE))

        val (_, web) = abrirPainel(i)
        assertEquals(base, shadowOf(web).lastLoadedUrl)
        val estado = falsa.pedidos.first { it.caminho == "/api/estado" }
        assertEquals("GET", estado.metodo)
        assertTrue("o cookie da sessão do WebView vai junto", estado.cabecalhos["cookie"].orEmpty().contains("painel_sessao=abc"))
        assertNull("GET sem X-Painel", estado.cabecalhos["x-painel"])
        assertTrue(TvFalsa.esperar { Tvs.lista(app).single().nome == "Sala" })
        assertEquals("o tema da TV vale no celular", "tiles", app.getSharedPreferences("visual", 0).getString("look", null))
        assertNotNull("pareada pelo QR: ponte de downloads", shadowOf(web).getJavascriptInterface("OneTvBaixar"))
        assertTrue("nenhuma tecla mandada só por abrir", falsa.pedidos.none { it.caminho.startsWith("/api/tela/") })
    }

    @Config(qualifiers = "pt")
    @Test fun fullPanelLinkInPortuguese() {
        tvFalsa = TvFalsa().also { it.responder("/api/estado", """{"logado":true}""") }
        val tv = salvar("c0c0c00a")
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val c = Robolectric.buildActivity(ControleActivity::class.java,
            Intent(app, ControleActivity::class.java).putExtra(ControleActivity.EXTRA_CHAVE, Pareamento.chave(tv))).setup().get()
        comTexto(c, "Painel completo").performClick()
        assertEquals(PainelActivity::class.java.name, shadowOf(c).nextStartedActivity?.component?.className)
    }

    /**
     * O pedido de 2 s da ControleActivity ainda está no ar quando o teste acaba; [TvFalsa.drenar] espera a resposta e
     * roda o que ela pôs na fila da tela ainda neste teste. Sem isso ela rodava ao montar o teste seguinte, antes de
     * existir ActivityThread (NPE do reentersWithDeviceKey na main, 07/12/2026).
     */
    @Test fun leavesNoTvRequestForTheNextTest() {
        tvFalsa = TvFalsa().also { it.responder("/api/estado", """{"logado":true}"""); it.atrasoMs = 400 }
        val tv = salvar("c0c0c00b")
        val c = Robolectric.buildActivity(ControleActivity::class.java,
            Intent(app, ControleActivity::class.java).putExtra(ControleActivity.EXTRA_CHAVE, Pareamento.chave(tv))).setup().get()
        fun noAr() = Thread.getAllStackTraces().keys.count { it.name == "ApiTv" && it.isAlive }
        assertTrue("o pedido devia estar no ar no fim do teste", noAr() > 0)
        assertFalse(ForaDeCasa.jaPerguntou(c, tv))
        TvFalsa.drenar()
        assertEquals(0, noAr())
        assertTrue("a resposta devia ter rodado ainda neste teste", ForaDeCasa.jaPerguntou(c, tv))
    }

    // ------------------------------------------------------------------ 406: sessão caída e chave de aparelho

    /** Sessão caída ("logado": false) com a chave de aparelho: entra sem PIN e o cookie novo vale para o WebView. */
    @Test fun reentersWithDeviceKey() {
        FakeKeystore.install()
        val falsa = TvFalsa().also { tvFalsa = it }
        falsa.responder("/api/estado", """{"logado":false}""")
        falsa.responder("/api/aparelho/entrar", """{"ok":true}""",
            cabecalhos = mapOf("Set-Cookie" to "painel_sessao=novo; Path=/; HttpOnly; Secure; SameSite=Strict"))
        val tv = salvar("c0c0c002")
        assertTrue(ChaveAparelho.guardar(app, tv, chave))
        val (_, web) = abrirPainel(intentDoPainel(tv))
        assertEquals(listOf("GET /api/estado", "POST /api/aparelho/entrar"), falsa.pedidos.map { "${it.metodo} ${it.caminho}" })
        val e = falsa.pedidos[1]
        assertEquals(chave, e.cabecalhos["x-aparelho"])
        assertEquals("1", e.cabecalhos["x-painel"])
        assertEquals("https://127.0.0.1:8444", e.cabecalhos["origin"])
        assertEquals("application/json", e.cabecalhos["content-type"])
        assertEquals("{}", e.corpo)
        assertTrue(CookieManager.getInstance().getCookie(base).orEmpty().contains("painel_sessao=novo"))
        assertEquals("a página abre depois de entrar", base, shadowOf(web).lastLoadedUrl)
    }

    /** Chave revogada no painel da TV (403): a chave e as chaves do relay desta TV saem; o painel abre para o PIN. */
    @Test fun revokedDeviceKeyIsForgotten() {
        FakeKeystore.install()
        val falsa = TvFalsa().also { tvFalsa = it }
        falsa.responder("/api/estado", """{"logado":false}""")
        falsa.responder("/api/aparelho/entrar", """{"erro":"aparelho sem acesso"}""", 403)
        val tv = salvar("c0c0c003")
        assertTrue(ChaveAparelho.guardar(app, tv, chave))
        val relay = app.getSharedPreferences("relay", 0)
        relay.edit().putString("tv:" + Pareamento.chave(tv), """{"id":"x","x":"y"}""").commit()
        val (_, web) = abrirPainel(intentDoPainel(tv))
        assertEquals(base, shadowOf(web).lastLoadedUrl)
        assertNull(ChaveAparelho.ler(app, tv))
        assertFalse(relay.contains("tv:" + Pareamento.chave(tv)))
        assertEquals("a TV continua salva", 1, Tvs.lista(app).size)
    }

    // ------------------------------------------------------------------ 406: certificado fixado no WebView

    @Test fun webViewAcceptsOnlyThePinnedCertificate() {
        val falsa = TvFalsa().also { tvFalsa = it }
        falsa.responder("/api/estado", """{"logado":true}""")
        val tv = salvar("c0c0c004")
        val (_, web) = abrirPainel(intentDoPainel(tv))
        val cliente = shadowOf(web).webViewClient

        val certo = TestSslErrorHandler()
        cliente.onReceivedSslError(web, certo, SslError(SslError.SSL_UNTRUSTED, SslCertificate(falsa.certificado), base))
        assertTrue("o certificado do QR passa", certo.proceeded)
        assertFalse(certo.cancelled)
        assertNull(ShadowToast.getTextOfLatestToast())

        fun recusa(cert: X509Certificate, url: String) {
            val h = TestSslErrorHandler()
            cliente.onReceivedSslError(web, h, SslError(SslError.SSL_UNTRUSTED, SslCertificate(cert), url))
            assertFalse(url, h.proceeded)
            assertTrue(url, h.cancelled)
        }
        recusa(outroCertificado(), base)                                  // outro aparelho no IP da TV
        recusa(falsa.certificado, "https://127.0.0.1:8443/")             // outra porta do mesmo IP
        recusa(falsa.certificado, "https://192.168.1.99:8444/")          // outro endereço
    }

    /** Depois do cancel() o WebView não avisa mais nada: o aviso e o botão têm de estar na tela, não uma página preta. */
    @Test fun changedCertificateShowsTheNoticeAtOnce() {
        val falsa = TvFalsa().also { tvFalsa = it }
        val tv = salvar("c0c0c00d")
        val (p, web) = abrirPainel(intentDoPainel(tv).putExtra(PainelActivity.EXTRA_TEXTO, "oi"))
        val cliente = shadowOf(web).webViewClient
        val aberto = shadowOf(web).lastLoadedUrl
        cliente.onReceivedSslError(web, TestSslErrorHandler(), SslError(SslError.SSL_UNTRUSTED, SslCertificate(falsa.certificado), "https://imagens.example/x.jpg"))
        assertFalse("imagem de outro site não é a chave da TV", comTexto(p, s(R.string.cel_enviar_de_novo)).isShown)
        cliente.onReceivedSslError(web, TestSslErrorHandler(), SslError(SslError.SSL_UNTRUSTED, SslCertificate(outroCertificado()), aberto))
        cliente.onPageFinished(web, aberto)
        assertTrue(comTexto(p, s(R.string.cel_cert_outro)).isShown)
        comTexto(p, s(R.string.cel_enviar_de_novo)).performClick()
        assertEquals("o texto compartilhado ainda não foi entregue", aberto, shadowOf(web).lastLoadedUrl)
        assertFalse(comTexto(p, s(R.string.cel_enviar_de_novo)).isShown)
    }

    // ------------------------------------------------------------------ 406: links

    @Test fun onlyTvAddressesStayInTheApp() {
        val falsa = TvFalsa().also { tvFalsa = it }
        falsa.responder("/api/estado", """{"logado":true}""")
        val tv = salvar("c0c0c005")
        val (p, web) = abrirPainel(intentDoPainel(tv))
        val cliente = shadowOf(web).webViewClient
        assertFalse(cliente.shouldOverrideUrlLoading(web, pedido("https://127.0.0.1:8444/#aba=apps")))
        assertFalse(cliente.shouldOverrideUrlLoading(web, pedido("http://127.0.0.1:8080/")))
        assertNull(shadowOf(p).nextStartedActivity)
        for (fora in listOf("https://example.com/ajuda", "http://127.0.0.1:9999/", "https://127.0.0.1:8443/")) {
            assertTrue(fora, cliente.shouldOverrideUrlLoading(web, pedido(fora)))
            val i = shadowOf(p).nextStartedActivity ?: error("$fora não foi para o navegador")
            assertEquals(Intent.ACTION_VIEW, i.action)
            assertEquals(fora, i.dataString)
        }
    }

    // ------------------------------------------------------------------ 406: TV que não responde

    private fun semTv(p: Activity): View = comTexto(p, s(R.string.cel_ctrl_sem_tv)).parent as View

    @Test fun tvOffShowsOwnNoticeAndTriesAgain() {
        val tv = salvar("c0c0c006", fp = "d4".repeat(32))   // nenhuma TV no ar em 127.0.0.1:8444
        val (p, web) = abrirPainel(intentDoPainel(tv))
        assertEquals(base, shadowOf(web).lastLoadedUrl)
        val cliente = shadowOf(web).webViewClient
        assertEquals(View.GONE, semTv(p).visibility)
        cliente.onReceivedError(web, pedido("$base/arte.jpg", principal = false), TestWebResourceError())
        assertEquals("erro de um pedaço da página não troca a tela", View.GONE, semTv(p).visibility)
        cliente.onReceivedError(web, pedido(base), TestWebResourceError())
        assertEquals(View.VISIBLE, semTv(p).visibility)
        val botao = comTexto(p, s(R.string.cel_enviar_de_novo))
        assertTrue(botao.isEnabled && botao.isClickable)
        botao.performClick()
        assertEquals(View.GONE, semTv(p).visibility)
        assertEquals(base, shadowOf(web).lastLoadedUrl)
    }

    /** Com o nome no Tailscale, o primeiro erro tenta o https do Tailscale; o aviso vem no segundo; "Tentar de novo" volta a casa. */
    @Test fun tvOffTriesTailscaleOnce() {
        val tv = salvar("c0c0c007", fp = "d4".repeat(32), ts = "sala.tail.ts.net")
        val (p, web) = abrirPainel(intentDoPainel(tv))
        val cliente = shadowOf(web).webViewClient
        cliente.onReceivedError(web, pedido(base), TestWebResourceError())
        assertEquals("https://sala.tail.ts.net:8443/", shadowOf(web).lastLoadedUrl)
        assertEquals(View.GONE, semTv(p).visibility)
        cliente.onReceivedError(web, pedido("https://sala.tail.ts.net:8443/"), TestWebResourceError())
        assertEquals(View.VISIBLE, semTv(p).visibility)
        comTexto(p, s(R.string.cel_enviar_de_novo)).performClick()
        assertEquals("casa primeiro, de novo", base, shadowOf(web).lastLoadedUrl)
        cliente.onReceivedError(web, pedido(base), TestWebResourceError())
        assertEquals("e o Tailscale de novo", "https://sala.tail.ts.net:8443/", shadowOf(web).lastLoadedUrl)
    }

    /** "Compartilhar" fora de casa: o link vai junto para o endereço do Tailscale (antes chegava lá um painel sem nada para mandar). */
    @Test fun shareGoesAlongToTheOutsideAddress() {
        val tv = salvar("c0c0c017", fp = "d4".repeat(32), ts = "sala.tail.ts.net")
        val (_, web) = abrirPainel(intentDoPainel(tv).putExtra(PainelActivity.EXTRA_TITULO, "Um vídeo")
            .putExtra(PainelActivity.EXTRA_TEXTO, "https://exemplo.org/v?a=1&b=2"))
        val consulta = "?titulo=Um%20v%C3%ADdeo&texto=&url=https%3A%2F%2Fexemplo.org%2Fv%3Fa%3D1%26b%3D2"
        assertEquals(base + consulta, shadowOf(web).lastLoadedUrl)
        shadowOf(web).webViewClient.onReceivedError(web, pedido(base + consulta), TestWebResourceError())
        assertEquals("https://sala.tail.ts.net:8443/$consulta", shadowOf(web).lastLoadedUrl)
    }

    /** O código do QR (entrar sem PIN) também vai junto. */
    @Test fun qrCodeGoesAlongToTheOutsideAddress() {
        val tv = salvar("c0c0c018", fp = "d4".repeat(32), ts = "sala.tail.ts.net")
        val frag = "#qr=" + "ab".repeat(24) + "&ir=apps"
        val (_, web) = abrirPainel(intentDoPainel(tv).putExtra(PainelActivity.EXTRA_FRAGMENTO, frag))
        assertEquals(base + frag, shadowOf(web).lastLoadedUrl)
        shadowOf(web).webViewClient.onReceivedError(web, pedido(base), TestWebResourceError())
        assertEquals("https://sala.tail.ts.net:8443/$frag", shadowOf(web).lastLoadedUrl)
    }

    /** Página que já abriu recebeu o link; se a TV cair depois, "Tentar de novo" não pergunta de novo se é para mandar. */
    @Test fun shareIsNotRepeatedAfterThePageOpened() {
        val falsa = TvFalsa().also { tvFalsa = it }
        falsa.responder("/api/estado", """{"logado":true}""")
        val tv = salvar("c0c0c019", ts = "sala.tail.ts.net")
        val (p, web) = abrirPainel(intentDoPainel(tv).putExtra(PainelActivity.EXTRA_TEXTO, "oi"))
        val cliente = shadowOf(web).webViewClient
        val primeira = shadowOf(web).lastLoadedUrl
        assertEquals("$base?titulo=&texto=oi&url=", primeira)
        cliente.onPageStarted(web, primeira, null); cliente.onPageFinished(web, primeira)
        cliente.onPageStarted(web, base, null)
        cliente.onReceivedError(web, pedido(base), TestWebResourceError())
        assertEquals("https://sala.tail.ts.net:8443/", shadowOf(web).lastLoadedUrl)
        cliente.onReceivedError(web, pedido("https://sala.tail.ts.net:8443/"), TestWebResourceError())
        comTexto(p, s(R.string.cel_enviar_de_novo)).performClick()
        assertEquals(base, shadowOf(web).lastLoadedUrl)
    }

    /** Aberto por fora, o Voltar sai do painel em vez de voltar para o endereço de casa que não respondeu. */
    @Test fun backDoesNotReturnToTheAddressThatFailed() {
        val tv = salvar("c0c0c020", fp = "d4".repeat(32), ts = "sala.tail.ts.net")
        val (_, web) = abrirPainel(intentDoPainel(tv))
        val cliente = shadowOf(web).webViewClient
        val fora = "https://sala.tail.ts.net:8443/"
        cliente.onPageStarted(web, base, null)
        cliente.onReceivedError(web, pedido(base), TestWebResourceError())
        cliente.onPageFinished(web, base)
        assertFalse("a página que falhou não conta como aberta", shadowOf(web).wasClearHistoryCalled())
        cliente.onPageStarted(web, fora, null); cliente.onPageFinished(web, fora)
        assertTrue("o histórico ainda leva à página que falhou", shadowOf(web).wasClearHistoryCalled())
    }

    /** Dividir a tela ou dobrar o celular não recria o painel (perderia a página aberta e repetiria o "Compartilhar"). */
    @Test fun splitScreenDoesNotRecreateThePanel() {
        val i = app.packageManager.getActivityInfo(android.content.ComponentName(app, PainelActivity::class.java), 0)
        val quer = android.content.pm.ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or android.content.pm.ActivityInfo.CONFIG_SCREEN_LAYOUT or
            android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE or android.content.pm.ActivityInfo.CONFIG_ORIENTATION
        assertEquals(quer, i.configChanges and quer)
    }

    // ------------------------------------------------------------------ 406: volume

    @Test fun volumeKeysGoToTheTvThroughThePage() {
        val falsa = TvFalsa().also { tvFalsa = it }
        falsa.responder("/api/estado", """{"logado":true}""")
        val tv = salvar("c0c0c008")
        val (p, web) = abrirPainel(intentDoPainel(tv))
        val antes = falsa.pedidos.size
        assertTrue(p.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)))
        val js = shadowOf(web).lastEvaluatedJavascript.orEmpty()
        assertTrue(js, "chamar('POST','/api/tela/tecla',{tecla:'volume+'})" in js)
        assertTrue("só com a página do painel aberta", js.startsWith("typeof chamar==='function'"))
        assertTrue(p.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP)))
        assertTrue(p.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN)))
        assertTrue("tecla:'volume-'" in shadowOf(web).lastEvaluatedJavascript.orEmpty())
        Thread.sleep(300)
        assertEquals("a tecla vai pela página (cookie e X-Painel dela), não por fora", antes, falsa.pedidos.size)
    }
}
