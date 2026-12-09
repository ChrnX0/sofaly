package br.paulo.onetv.celular.fluxos

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.TextView
import br.paulo.onetv.celular.Baixar
import br.paulo.onetv.celular.ControleActivity
import br.paulo.onetv.celular.PainelActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.Tvs
import org.json.JSONObject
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowToast

/**
 * Fluxos do controle remoto e do download de arquivo contra a [TvFalsa] (09/12/2026, rodada "testar o app do celular
 * como o painel foi testado"): tecla que dá certo, sessão caída (401), TV desligada / sem rede, TV que recusa (500),
 * certificado trocado, e o download direto da aba Arquivos (200, 401, 404, redirecionamento, certificado de outra TV).
 * O pareamento, o PIN, o Transmitir e o Enviar já têm os seus (ParearPeloQrTest, FullPanelTest, TransmitirActivityTest,
 * EnviarActivityTest); o PIN em si mora na página do painel e foi coberto no Chromium (scripts/painel-interacao.mjs).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class RemoteAndDownloadFlowTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)
    private var tvFalsa: TvFalsa? = null
    private var outra: TvFalsa? = null

    @Before fun preparar() { FakeKeystore.install(); ShadowToast.reset() }

    @After fun parar() {
        TvFalsa.drenar()
        tvFalsa?.parar(); outra?.parar()
        CookieManager.getInstance().removeAllCookies(null)
    }

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun todos(a: Activity) = textos(a.window.decorView).map { it.text.toString() }

    private fun porDescricao(v: View, d: String): View? {
        if (v.contentDescription?.toString() == d) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) porDescricao(v.getChildAt(i), d)?.let { return it }
        return null
    }

    private fun tvNoAr(): TvFalsa = TvFalsa().also { f ->
        tvFalsa = f
        f.responder("/api/estado", """{"logado":true,"aparelho":"Sala"}""")
        f.responder("/api/tela/tecla", """{"ok":true}""")
    }

    private fun sala(fp: String = tvFalsa!!.fp): Pareamento.Tv =
        Pareamento.Tv("Sala", "127.0.0.1", fp, "", "aaaa0001", "").also { Tvs.guardar(app, it) }

    private fun teclas() = tvFalsa!!.pedidos.filter { it.caminho == "/api/tela/tecla" }

    private fun abrirControle(tv: Pareamento.Tv) = Robolectric.buildActivity(ControleActivity::class.java,
        Intent(app, ControleActivity::class.java).putExtra(ControleActivity.EXTRA_CHAVE, Pareamento.chave(tv))).setup().get()

    /** Aperta o botão ⏯ (a tecla "play") e espera o pedido chegar na TV. */
    private fun apertarPlay(c: ControleActivity, n: Int) {
        val b = porDescricao(c.window.decorView, s(R.string.cel_ctrl_play)) ?: error("sem o botão play: ${todos(c)}")
        assertTrue(b.performClick())
        assertTrue("a tecla não chegou", TvFalsa.esperar { teclas().size >= n })
    }

    // ------------------------------------------------------------------ controle remoto

    @Test fun tecla_ok_mandaAoPainelSemAvisoDeErro() {
        tvNoAr()
        val c = abrirControle(sala())
        apertarPlay(c, 1)
        val erros = listOf(R.string.cel_ctrl_sem_tv, R.string.cel_ctrl_recusou, R.string.cel_ctrl_entrar, R.string.cel_ctrl_cert_novo).map { s(it) }
        TvFalsa.esperar(1_000) { false }
        assertTrue("apareceu aviso de erro com a TV ok: ${todos(c)}", todos(c).none { it in erros })
        assertEquals("play", JSONObject(teclas().single().corpo).getString("tecla"))
    }

    @Test fun sessaoCaida401_abreOPainelUmaVezSoEDiz() {
        val f = tvNoAr()
        f.responder("/api/tela/tecla", """{"erro":"entre com o PIN"}""", 401)
        val c = abrirControle(sala())
        apertarPlay(c, 1)
        assertTrue("sem o pedido de PIN na tela: ${todos(c)}", TvFalsa.esperar { s(R.string.cel_ctrl_entrar) in todos(c) })
        val painel = shadowOf(c).nextStartedActivity ?: error("o painel não abriu para o PIN")
        assertEquals(PainelActivity::class.java.name, painel.component?.className)
        assertEquals("127.0.0.1", painel.getStringExtra(PainelActivity.EXTRA_IP))
        // Segunda tecla com a sessão ainda caída: não abre outro painel por cima do primeiro.
        apertarPlay(c, 2)
        TvFalsa.esperar(1_500) { shadowOf(c).nextStartedActivity != null }
        assertEquals(null, shadowOf(c).nextStartedActivity)
    }

    @Test fun tvDesligada_dizQueNaoRespondeESemTravar() {
        val tv = Pareamento.Tv("Sala", "127.0.0.1", "a".repeat(64), "", "aaaa0001", "").also { Tvs.guardar(app, it) }
        val c = abrirControle(tv)   // nenhuma TvFalsa: conexão recusada
        val b = porDescricao(c.window.decorView, s(R.string.cel_ctrl_play)) ?: error("sem o botão play")
        b.performClick()
        assertTrue("sem o aviso de TV sem resposta: ${todos(c)}", TvFalsa.esperar(15_000) { s(R.string.cel_ctrl_sem_tv) in todos(c) })
        assertFalse(c.isFinishing)
    }

    @Test fun tvRecusa500_dizQueNaoPodeAgora() {
        val f = tvNoAr()
        f.responder("/api/tela/tecla", """{"erro":"x"}""", 500)
        val c = abrirControle(sala())
        apertarPlay(c, 1)
        assertTrue("sem o aviso de recusa: ${todos(c)}", TvFalsa.esperar { s(R.string.cel_ctrl_recusou) in todos(c) })
    }

    @Test fun certificadoTrocado_mandaLerOQrDeNovo() {
        tvNoAr()
        val c = abrirControle(sala(fp = "b".repeat(64)))   // a impressão salva não é a da TV
        val b = porDescricao(c.window.decorView, s(R.string.cel_ctrl_play)) ?: error("sem o botão play")
        b.performClick()
        assertTrue("sem o aviso de certificado novo: ${todos(c)}", TvFalsa.esperar(10_000) { s(R.string.cel_ctrl_cert_novo) in todos(c) })
        assertTrue("a tecla não pode chegar a um certificado desconhecido", teclas().isEmpty())
    }

    /** Trocar de TV: o controle de outra TV vira a "última usada" (é a que a notificação e o bloco abrem). */
    @Test fun trocarDeTv_aUltimaUsadaPassaParaAOutra() {
        tvNoAr()
        val a = sala()
        val b = Pareamento.Tv("Quarto", "192.168.0.20", "f".repeat(64), "", "bbbb0002", "").also { Tvs.guardar(app, it) }
        val ca = abrirControle(a)
        assertEquals(a, br.paulo.onetv.celular.ApiTv.ultima(app))
        assertTrue(todos(ca).contains("Sala"))
        ca.pause().stop().destroy()
        val cb = abrirControle(b)
        assertEquals(b, br.paulo.onetv.celular.ApiTv.ultima(app))
        assertTrue(todos(cb).contains("Quarto"))
        assertFalse(todos(cb).contains("Sala"))
        cb.pause().stop().destroy()
    }

    // ------------------------------------------------------------------ download direto (aba Arquivos)

    private fun baixar(tv: Pareamento.Tv, caminho: String, nome: String = "a.bin") {
        Baixar.direto(app, tv, "https://127.0.0.1:8444$caminho", nome, null)
    }

    private fun esperarToast(): String? {
        TvFalsa.esperar(15_000) { ShadowToast.getTextOfLatestToast() != null }
        return ShadowToast.getTextOfLatestToast()
    }

    @Test fun download200_mandaCookieDaSessaoESalva() {
        val f = tvNoAr()
        f.responder("/api/arquivos/baixar", "conteudo-do-arquivo", 200)
        CookieManager.getInstance().setCookie("https://127.0.0.1:8444/", "painel_sessao=abc")
        baixar(sala(), "/api/arquivos/baixar?c=%2Fa.bin")
        assertEquals(s(R.string.cel_baixado, "a.bin"), esperarToast())
        val p = f.pedidos.single { it.caminho.startsWith("/api/arquivos/baixar") }
        assertTrue("sem o cookie da sessão: ${p.cabecalhos}", p.cabecalhos["cookie"].orEmpty().contains("painel_sessao=abc"))
    }

    @Test fun download401_pedeOPinEChamaOPainelEmVezDeMandarTentarDeNovo() {
        val f = tvNoAr()
        f.responder("/api/arquivos/baixar", """{"erro":"entre com o PIN"}""", 401)
        var caiu = 0
        Baixar.direto(app, sala(), "https://127.0.0.1:8444/api/arquivos/baixar", "a.bin", null) { caiu++ }
        assertEquals(s(R.string.cel_ctrl_entrar), esperarToast())
        assertEquals(1, caiu)
        assertEquals(1, f.pedidos.count { it.caminho.startsWith("/api/arquivos/baixar") })
    }

    @Test fun download404_avisaQueNaoSalvou() {
        tvNoAr()   // sem resposta combinada para o caminho: 404
        baixar(sala(), "/api/arquivos/some")
        assertEquals(s(R.string.cel_baixar_falhou), esperarToast())
    }

    @Test fun downloadRedirecionado_naoSegueEnemMandaOCookieAOutroLugar() {
        val f = tvNoAr()
        f.responder("/api/arquivos/baixar", "", 302, mapOf("Location" to "https://127.0.0.1:8444/outro"))
        f.responder("/outro", "nao-pode-baixar", 200)
        CookieManager.getInstance().setCookie("https://127.0.0.1:8444/", "painel_sessao=abc")
        baixar(sala(), "/api/arquivos/baixar")
        assertEquals(s(R.string.cel_baixar_falhou), esperarToast())
        assertTrue("seguiu o redirecionamento", f.pedidos.none { it.caminho == "/outro" })
    }

    @Test fun downloadComCertificadoDeOutraTv_naoBaixa() {
        tvNoAr()
        val f = tvFalsa!!
        f.responder("/api/arquivos/baixar", "segredo", 200)
        baixar(sala(fp = "c".repeat(64)), "/api/arquivos/baixar")
        assertEquals(s(R.string.cel_baixar_falhou), esperarToast())
        assertTrue("o pedido não pode ter passado pelo certificado errado", f.pedidos.none { it.caminho.startsWith("/api/arquivos/baixar") })
    }

    @Test fun downloadSemRede_avisaQueNaoSalvou() {
        val tv = Pareamento.Tv("Sala", "127.0.0.1", "a".repeat(64), "", "aaaa0001", "").also { Tvs.guardar(app, it) }
        baixar(tv, "/api/arquivos/baixar")   // nenhuma TvFalsa: conexão recusada
        assertNotNullToast(esperarToast())
    }

    private fun assertNotNullToast(t: String?) {
        assertNotNull("sem aviso nenhum com a TV fora do ar", t)
        assertEquals(s(R.string.cel_baixar_falhou), t)
    }
}
