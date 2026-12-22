package br.paulo.onetv.celular.fluxos

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.TextView
import br.paulo.onetv.celular.ControleActivity
import br.paulo.onetv.celular.PainelActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.QrScannerActivity
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.Tvs
import br.paulo.onetv.celular.TvsActivity
import com.google.zxing.client.android.Intents
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

/**
 * Checklist do app do celular, itens 402 (lista de TVs e parear pelo QR), 405 (várias casas) e 416 (câmera negada),
 * de ponta a ponta (03/12/2026): a TvsActivity de verdade, o resultado do leitor de QR como o ZXing devolve, os
 * diálogos que a pessoa vê, o que fica salvo e a tela que abre depois. O PainelActivity fala com uma TV de mentira
 * ([TvFalsa]) pelo https com o certificado fixado. CameraNegadaTest lê a fonte; aqui a tela roda.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ParearPeloQrTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)

    private val codigo = "0123456789abcdef0123456789abcdef0123456789abcdef"
    private val fpA = "a1".repeat(32)
    private val fpB = "b2".repeat(32)
    private var tvFalsa: TvFalsa? = null
    /** PackageManager.ACTION_REQUEST_PERMISSIONS (escondida no SDK): a pergunta de permissão do Android. */
    private val PEDIR_PERMISSAO = "android.content.pm.action.REQUEST_PERMISSIONS"

    @After fun parar() { TvFalsa.drenar(); tvFalsa?.parar() }

    // ------------------------------------------------------------------ ajudas

    private fun lista(): ActivityController<TvsActivity> = Robolectric.buildActivity(TvsActivity::class.java).setup()

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun raiz(a: Activity): View = a.window.decorView

    private fun comTexto(a: Activity, t: String): TextView =
        textos(raiz(a)).firstOrNull { it.text.toString() == t } ?: error("sem \"$t\" na tela: ${textos(raiz(a)).map { it.text }}")

    /** A linha (cartão clicável) que tem este título. */
    private fun linha(a: Activity, titulo: String): View = comTexto(a, titulo).parent as View

    private fun <T : View> acharNa(v: View, tipo: Class<T>): T? = when {
        tipo.isInstance(v) -> tipo.cast(v)
        v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { acharNa(v.getChildAt(it), tipo) }
        else -> null
    }

    private fun ultimoDialogo(): AlertDialog = ShadowAlertDialog.getLatestAlertDialog() ?: error("nenhum diálogo")

    private fun apertar(d: AlertDialog, qual: Int) { d.getButton(qual).performClick(); ShadowLooper.idleMainLooper() }

    /**
     * A próxima tela aberta esperando resposta (leitor de QR ou a pergunta de permissão do Android). O Robolectric
     * também a põe na lista de telas abertas: sai de lá junto, para [proximaTela] só ver o que veio depois.
     */
    private fun proximoPedido(a: Activity): org.robolectric.shadows.ShadowActivity.IntentForResult? {
        val r = shadowOf(a).nextStartedActivityForResult ?: return null
        val mesma = shadowOf(a).nextStartedActivity
        assertTrue("fora de ordem: $mesma", mesma != null && mesma.filterEquals(r.intent))
        return r
    }

    /** Toca em "Ler o QR da TV" com a câmera liberada e devolve o leitor que abriu. */
    private fun abrirLeitor(a: TvsActivity): Intent {
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        comTexto(a, s(R.string.cel_ler_qr)).performClick()
        val r = proximoPedido(a) ?: error("o leitor não abriu")
        assertEquals(7, r.requestCode)
        return r.intent
    }

    /** O leitor devolve o texto lido, como o ZXing (Intents.Scan.RESULT). */
    private fun lerQr(a: TvsActivity, texto: String) {
        val pedido = abrirLeitor(a)
        shadowOf(a).receiveResult(pedido, Activity.RESULT_OK, Intent().putExtra(Intents.Scan.RESULT, texto))
        ShadowLooper.idleMainLooper()
    }

    private fun proximaTela(a: Activity): Intent? = shadowOf(a).nextStartedActivity

    private fun qr(ip: String = "192.168.1.50", id: String = "1a2b3c4d", fp: String = fpA, extra: String = "&ir=controle") =
        "http://$ip:8080/#qr=$codigo&fp=$fp&id=$id$extra"

    // ------------------------------------------------------------------ 402: lista e QR

    @Test fun listaVaziaMostraOQueFazer() {
        val a = lista().get()
        comTexto(a, s(R.string.cel_titulo))
        comTexto(a, s(R.string.cel_vazio))
        val b = comTexto(a, s(R.string.cel_ler_qr))
        assertTrue(b.isEnabled && b.isClickable)
        assertTrue(Tvs.lista(app).isEmpty())
    }

    @Config(qualifiers = "pt")
    @Test fun listaVaziaEmPortugues() {
        val a = lista().get()
        comTexto(a, "Suas TVs")
        comTexto(a, "Ler o QR da TV")
        assertTrue(textos(raiz(a)).any { it.text.startsWith("Nenhuma TV ainda.") })
    }

    @Test fun botaoAbreOLeitorDeQrEmPe() {
        val a = lista().get()
        val leitor = abrirLeitor(a)
        assertEquals(QrScannerActivity::class.java.name, leitor.component?.className)
        assertEquals(s(R.string.cel_aponte), leitor.getStringExtra(Intents.Scan.PROMPT_MESSAGE))
        assertEquals("QR_CODE", leitor.getStringExtra(Intents.Scan.FORMATS))
    }

    @Test fun qrValidoSalvaATvEAbreOPainelComOCodigo() {
        val c = lista(); val a = c.get()
        lerQr(a, qr())
        assertEquals(listOf(Pareamento.Tv("TV", "192.168.1.50", fpA, "", "1a2b3c4d", "")), Tvs.lista(app))
        assertNull("TV nova sem outras: não pergunta a casa", ShadowAlertDialog.getLatestAlertDialog())
        val painel = proximaTela(a) ?: error("o painel não abriu")
        assertEquals(PainelActivity::class.java.name, painel.component?.className)
        assertEquals("#qr=$codigo&ir=controle", painel.getStringExtra(PainelActivity.EXTRA_FRAGMENTO))
        assertEquals("id:1a2b3c4d", painel.getStringExtra(PainelActivity.EXTRA_CHAVE))
        assertEquals("192.168.1.50", painel.getStringExtra(PainelActivity.EXTRA_IP))
        // Volta para a lista: a TV aparece com a conexão segura; tocar abre o controle, segurar oferece esquecer.
        c.pause().resume()
        comTexto(a, s(R.string.cel_pareada_segura_curta))
        val l = linha(a, "TV")
        assertTrue(l.hasOnLongClickListeners())
        l.performClick()
        val controle = proximaTela(a) ?: error("tocar na TV não abriu nada")
        assertEquals(ControleActivity::class.java.name, controle.component?.className)
        assertEquals("id:1a2b3c4d", controle.getStringExtra(ControleActivity.EXTRA_CHAVE))
    }

    @Test fun qrDaPrimeiraConfiguracaoAbreOHttpSemPonte() {
        val c = lista(); val a = c.get()
        lerQr(a, "http://192.168.1.50:8080/#primeira=$codigo")
        val tv = Tvs.lista(app).single()
        assertEquals("", tv.fp)
        val painel = proximaTela(a) ?: error("o painel não abriu")
        assertEquals("#primeira=$codigo", painel.getStringExtra(PainelActivity.EXTRA_FRAGMENTO))
        val p = Robolectric.buildActivity(PainelActivity::class.java, painel).setup().get()
        val web = acharNa(raiz(p), WebView::class.java)!!
        assertEquals("http://192.168.1.50:8080/#primeira=$codigo", shadowOf(web).lastLoadedUrl)
        assertNull("sem certificado fixado, sem ponte de downloads", shadowOf(web).getJavascriptInterface("OneTvBaixar"))
        // Na lista ela fica "rede de casa"; tocar abre o painel (entrar com o PIN), não o controle nativo.
        c.pause().resume()
        comTexto(a, s(R.string.cel_pareada_http_curta))
        linha(a, "TV").performClick()
        val depois = proximaTela(a) ?: error("tocar na TV não abriu nada")
        assertEquals(PainelActivity::class.java.name, depois.component?.className)
        assertNull("sem o código do QR de novo", depois.getStringExtra(PainelActivity.EXTRA_FRAGMENTO))
    }

    @Test fun qrDeForaNaoSalvaNemAbre() {
        for (texto in listOf("https://exemplo.com", "http://8.8.8.8:8080/#qr=$codigo", "http://192.168.1.50:9090/#qr=$codigo",
                "http://192.168.1.50:8080/#qr=curto", "WIFI:S:casa;P:senha;;")) {
            val a = lista().get()
            lerQr(a, texto)
            val d = ultimoDialogo()
            assertEquals(texto, s(R.string.cel_qr_invalido), shadowOf(d).message.toString())
            assertTrue(texto, Tvs.lista(app).isEmpty())
            assertNull(texto, proximaTela(a))
            d.dismiss()
        }
    }

    @Config(qualifiers = "pt")
    @Test fun qrDeForaExplicaEmPortugues() {
        val a = lista().get()
        lerQr(a, "https://exemplo.com")
        assertTrue(shadowOf(ultimoDialogo()).message.toString().startsWith("Este não é um código da TV."))
    }

    @Test fun leitorFechadoSemLerNaoFazNada() {
        val a = lista().get()
        val pedido = abrirLeitor(a)
        shadowOf(a).receiveResult(pedido, Activity.RESULT_CANCELED, null)
        ShadowLooper.idleMainLooper()
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
        assertTrue(Tvs.lista(app).isEmpty())
        assertNull(proximaTela(a))
    }

    @Test fun certificadoNovoEsqueceAsChavesDaTvAntiga() {
        val antiga = Pareamento.Tv("Sala", "192.168.1.50", fpA, "", "1a2b3c4d", "")
        Tvs.guardar(app, antiga)
        val k = Pareamento.chave(antiga)
        app.getSharedPreferences("aparelho", 0).edit().putString(k, "cifrada").commit()
        app.getSharedPreferences("relay", 0).edit().putString("tv:$k", """{"id":"x","x":"y"}""").commit()
        val a = lista().get()
        lerQr(a, qr(fp = fpB))
        val l = Tvs.lista(app)
        assertEquals(1, l.size)
        assertEquals(fpB, l[0].fp)
        assertEquals("o nome mostrado fica", "Sala", l[0].nome)
        assertFalse("chave de aparelho não passa para outro certificado", app.getSharedPreferences("aparelho", 0).contains(k))
        assertFalse(app.getSharedPreferences("relay", 0).contains("tv:$k"))
        assertNull("TV conhecida: não pergunta a casa", ShadowAlertDialog.getLatestAlertDialog())
    }

    @Test fun mesmoCertificadoGuardaAsChaves() {
        val antiga = Pareamento.Tv("Sala", "192.168.1.50", fpA, "", "1a2b3c4d", "")
        Tvs.guardar(app, antiga)
        val k = Pareamento.chave(antiga)
        app.getSharedPreferences("aparelho", 0).edit().putString(k, "cifrada").commit()
        val a = lista().get()
        lerQr(a, qr(fp = fpA))
        assertEquals(listOf(antiga), Tvs.lista(app))
        assertTrue(app.getSharedPreferences("aparelho", 0).contains(k))
    }

    /** O painel aberto depois do QR vai pelo https da TV com o certificado do QR, e a TV dá o nome dela. */
    @Test fun painelUsaOHttpsFixadoEPegaONomeDaTv() {
        val falsa = TvFalsa().also { tvFalsa = it }
        falsa.responder("/api/estado", """{"logado":true,"aparelho":"Sala"}""")
        val tv = Pareamento.Tv("TV", "127.0.0.1", falsa.fp, "", "5e5e5e5e", "")
        Tvs.guardar(app, tv)
        val i = Intent(app, PainelActivity::class.java).putExtra(PainelActivity.EXTRA_IP, tv.ip)
            .putExtra(PainelActivity.EXTRA_CHAVE, Pareamento.chave(tv)).putExtra(PainelActivity.EXTRA_FRAGMENTO, "#qr=$codigo&ir=controle")
        val p = Robolectric.buildActivity(PainelActivity::class.java, i).setup().get()
        val web = acharNa(raiz(p), WebView::class.java)!!
        assertTrue("o painel não abriu", TvFalsa.esperar { shadowOf(web).lastLoadedUrl != null })
        assertEquals("https://127.0.0.1:8444/#qr=$codigo&ir=controle", shadowOf(web).lastLoadedUrl)
        val estado = falsa.pedidos.first()
        assertEquals("GET", estado.metodo)
        assertEquals("/api/estado", estado.caminho)
        assertNull(estado.cabecalhos["origin"]); assertNull(estado.cabecalhos["x-painel"])
        assertEquals("Sala", Tvs.lista(app).single().nome)
        assertNotNull("pareada pelo QR: ponte de downloads", shadowOf(web).getJavascriptInterface("OneTvBaixar"))
    }

    /** Outro aparelho no IP da TV (certificado diferente do QR): o app não carrega nada dele. */
    @Test fun painelRecusaOutroCertificado() {
        val falsa = TvFalsa().also { tvFalsa = it }
        falsa.responder("/api/estado", """{"logado":true,"aparelho":"Impostor"}""")
        val tv = Pareamento.Tv("TV", "127.0.0.1", fpA, "", "6f6f6f6f", "")
        Tvs.guardar(app, tv)
        val i = Intent(app, PainelActivity::class.java).putExtra(PainelActivity.EXTRA_CHAVE, Pareamento.chave(tv))
        val p = Robolectric.buildActivity(PainelActivity::class.java, i).setup().get()
        val web = acharNa(raiz(p), WebView::class.java)!!
        assertTrue(TvFalsa.esperar { shadowOf(web).lastLoadedUrl != null })
        assertTrue("nenhum pedido passou do TLS", falsa.pedidos.isEmpty())
        assertEquals("o nome do impostor não entra", "TV", Tvs.lista(app).single().nome)
    }

    // ------------------------------------------------------------------ 405: várias casas

    private val tvDeCasa = Pareamento.Tv("Sala", "192.168.1.50", fpA, "", "aaaa0001", "")

    @Test fun tvNovaPerguntaACasaECriaOutra() {
        Tvs.guardar(app, tvDeCasa)
        val c = lista(); val a = c.get()
        lerQr(a, qr(ip = "192.168.1.60", id = "bbbb0002", fp = fpB))
        val d = ultimoDialogo()
        assertEquals(s(R.string.cel_casa_qual), shadowOf(d).title.toString())
        assertEquals(listOf(s(R.string.cel_casa_padrao), s(R.string.cel_casa_nova)), shadowOf(d).items.map { it.toString() })
        assertEquals("nada salvo antes da resposta", 1, Tvs.lista(app).size)
        assertNull(proximaTela(a))
        shadowOf(d).clickOnItem(1)
        ShadowLooper.idleMainLooper()
        val nome = ultimoDialogo()
        assertNotSame(d, nome)
        assertEquals(s(R.string.cel_casa_nova), shadowOf(nome).title.toString())
        val campo = acharNa(nome.window!!.decorView, EditText::class.java)!!
        assertEquals(s(R.string.cel_casa_dica), campo.hint.toString())
        campo.setText("  Casa   da Praia!! ")
        apertar(nome, AlertDialog.BUTTON_POSITIVE)
        val nova = Tvs.lista(app).first { it.id == "bbbb0002" }
        assertEquals("Casa da Praia", nova.casa)
        assertEquals(PainelActivity::class.java.name, proximaTela(a)?.component?.className)
        // A lista mostra as duas casas, cada uma com o nome em cima das suas TVs.
        c.pause().resume()
        val t = textos(raiz(a)).map { it.text.toString() }
        val praia = t.indexOf("Casa da Praia"); val casa = t.indexOf(s(R.string.cel_casa_padrao))
        assertTrue(t.toString(), praia >= 0 && casa >= 0)
        assertEquals("a TV nova vem logo abaixo da casa dela", "TV", t[praia + 1])
        assertEquals("Sala", t[casa + 1])
    }

    @Test fun escolherACasaQueJaExisteNaoCriaCabecalho() {
        Tvs.guardar(app, tvDeCasa)
        val c = lista(); val a = c.get()
        lerQr(a, qr(ip = "192.168.1.60", id = "bbbb0002", fp = fpB))
        shadowOf(ultimoDialogo()).clickOnItem(0)
        ShadowLooper.idleMainLooper()
        assertEquals(listOf("", ""), Tvs.lista(app).map { it.casa })
        assertEquals(PainelActivity::class.java.name, proximaTela(a)?.component?.className)
        c.pause().resume()
        assertTrue(textos(raiz(a)).none { it.text.toString() == s(R.string.cel_casa_padrao) })
    }

    @Test fun cancelarAPerguntaNaoSalvaNemAbre() {
        Tvs.guardar(app, tvDeCasa)
        val a = lista().get()
        lerQr(a, qr(ip = "192.168.1.60", id = "bbbb0002", fp = fpB))
        apertar(ultimoDialogo(), AlertDialog.BUTTON_NEGATIVE)
        assertEquals(listOf(tvDeCasa), Tvs.lista(app))
        assertNull(proximaTela(a))
        // E cancelar o nome da casa nova também não.
        lerQr(a, qr(ip = "192.168.1.60", id = "bbbb0002", fp = fpB))
        shadowOf(ultimoDialogo()).clickOnItem(1); ShadowLooper.idleMainLooper()
        apertar(ultimoDialogo(), AlertDialog.BUTTON_NEGATIVE)
        assertEquals(listOf(tvDeCasa), Tvs.lista(app))
        assertNull(proximaTela(a))
    }

    /**
     * A casa dos pais também tem a TV em 192.168.1.50 (o IP de casa se repete). O QR dela tem outro id e outro
     * certificado: é outra TV. O app tem de perguntar a casa e guardar as duas, sem esquecer a TV de casa (nem a chave).
     */
    @Test fun mesmoIpEmOutraCasaSaoDuasTvs() {
        Tvs.guardar(app, tvDeCasa)
        val k = Pareamento.chave(tvDeCasa)
        app.getSharedPreferences("aparelho", 0).edit().putString(k, "cifrada").commit()
        val c = lista(); val a = c.get()
        lerQr(a, qr(ip = "192.168.1.50", id = "cccc0003", fp = fpB))
        val d = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull("outra TV no mesmo IP: tem de perguntar a casa", d)
        assertEquals(s(R.string.cel_casa_qual), shadowOf(d).title.toString())
        shadowOf(d).clickOnItem(1); ShadowLooper.idleMainLooper()
        val nome = ultimoDialogo()
        acharNa(nome.window!!.decorView, EditText::class.java)!!.setText("Pais")
        apertar(nome, AlertDialog.BUTTON_POSITIVE)
        val l = Tvs.lista(app)
        assertEquals(2, l.size)
        assertTrue("a TV de casa continua", l.contains(tvDeCasa))
        assertEquals(Pareamento.Tv("TV", "192.168.1.50", fpB, "", "cccc0003", "Pais"), l.first { it.id == "cccc0003" })
        assertTrue("a chave da TV de casa fica", app.getSharedPreferences("aparelho", 0).contains(k))
        c.pause().resume()
        assertEquals(2, textos(raiz(a)).count { it.text.toString() == s(R.string.cel_pareada_segura, "192.168.1.50") })
    }

    /** Digitar o nome da casa que o app mostra para a casa sem nome ("Home"/"Casa") é a mesma casa, não uma segunda. */
    @Test fun nomeIgualAoDaCasaPadraoFicaNela() {
        Tvs.guardar(app, tvDeCasa)
        val c = lista(); val a = c.get()
        lerQr(a, qr(ip = "192.168.1.60", id = "bbbb0002", fp = fpB))
        shadowOf(ultimoDialogo()).clickOnItem(1); ShadowLooper.idleMainLooper()
        val nome = ultimoDialogo()
        acharNa(nome.window!!.decorView, EditText::class.java)!!.setText(" ${s(R.string.cel_casa_padrao).uppercase()} ")
        apertar(nome, AlertDialog.BUTTON_POSITIVE)
        assertEquals(listOf("", ""), Tvs.lista(app).map { it.casa })
        c.pause().resume()
        assertEquals(0, textos(raiz(a)).count { it.text.toString() == s(R.string.cel_casa_padrao) })
    }

    /** Uma casa já salva digitada com outra caixa ("casa da praia") é a mesma casa. */
    @Test fun nomeDeCasaExistenteComOutraCaixaFicaNela() {
        Tvs.guardar(app, tvDeCasa)
        Tvs.guardar(app, Pareamento.Tv("Quarto", "192.168.0.9", fpB, "", "dddd0004", "Casa da Praia"))
        val a = lista().get()
        lerQr(a, qr(ip = "192.168.0.10", id = "eeee0005", fp = "c3".repeat(32)))
        shadowOf(ultimoDialogo()).clickOnItem(2); ShadowLooper.idleMainLooper()
        val nome = ultimoDialogo()
        acharNa(nome.window!!.decorView, EditText::class.java)!!.setText("casa da praia")
        apertar(nome, AlertDialog.BUTTON_POSITIVE)
        assertEquals("Casa da Praia", Tvs.lista(app).first { it.id == "eeee0005" }.casa)
    }

    @Config(qualifiers = "pt")
    @Test fun perguntaDaCasaEmPortugues() {
        Tvs.guardar(app, tvDeCasa)
        val a = lista().get()
        lerQr(a, qr(ip = "192.168.1.60", id = "bbbb0002", fp = fpB))
        val d = ultimoDialogo()
        assertEquals("Em qual casa fica esta TV?", shadowOf(d).title.toString())
        assertEquals(listOf("Casa", "Outra casa…"), shadowOf(d).items.map { it.toString() })
        shadowOf(d).clickOnItem(1); ShadowLooper.idleMainLooper()
        assertEquals("ex.: Praia, Casa da mãe", acharNa(ultimoDialogo().window!!.decorView, EditText::class.java)!!.hint.toString())
    }

    // ------------------------------------------------------------------ proposta C (vieses 15/12): 1ª abertura

    /** Aberto pelo ícone do app, como o Android abre (ACTION_MAIN). */
    private fun peloIcone(): TvsActivity = Robolectric.buildActivity(TvsActivity::class.java, Intent(Intent.ACTION_MAIN)).setup().get()

    @Test fun primeiraAberturaPeloIconeJaAbreOLeitor() {
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        val a = peloIcone()
        val r = proximoPedido(a) ?: error("sem TV, aberto pelo ícone, o leitor não abriu sozinho")
        assertEquals(7, r.requestCode)
        assertNull("abre uma vez só", proximoPedido(a))
    }

    @Test fun primeiraAberturaSemCameraPedeACamera() {
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        val a = peloIcone()
        assertEquals(8, shadowOf(a).lastRequestedPermission?.requestCode)
        pedidoPermissao = proximoPedido(a)?.intent
        assertEquals(PEDIR_PERMISSAO, pedidoPermissao?.action)
        responder(a, arrayOf(Manifest.permission.CAMERA), intArrayOf(PackageManager.PERMISSION_DENIED))
        // Negou: na próxima abertura não insiste, só mostra a lista com o botão.
        val b = peloIcone()
        assertNull("negou a câmera: não pede de novo sozinho", shadowOf(b).nextStartedActivityForResult)
        comTexto(b, s(R.string.cel_ler_qr))
    }

    @Test fun comTvSalvaOIconeNaoAbreOLeitor() {
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        Tvs.guardar(app, Pareamento.Tv("Sala", "192.168.1.50", "", "", "aaaa0001", ""))
        Tvs.guardar(app, Pareamento.Tv("Quarto", "192.168.1.51", "", "", "aaaa0002", ""))
        val a = peloIcone()
        assertNull("já tem TV: mostra a lista", shadowOf(a).nextStartedActivityForResult)
    }

    // ------------------------------------------------------------------ 416: câmera negada

    private fun negarCamera(a: TvsActivity): org.robolectric.shadows.ShadowActivity.PermissionsRequest {
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        comTexto(a, s(R.string.cel_ler_qr)).performClick()
        val p = shadowOf(a).lastRequestedPermission ?: error("não pediu a câmera")
        assertEquals(listOf(Manifest.permission.CAMERA), p.requestedPermissions.toList())
        assertEquals(8, p.requestCode)
        // A pergunta do Android (no Robolectric, uma tela para resultado) e nada mais: o leitor não abre.
        pedidoPermissao = proximoPedido(a)?.intent
        assertEquals(PEDIR_PERMISSAO, pedidoPermissao?.action)
        assertNull("sem a câmera o leitor não abre", proximoPedido(a))
        return p
    }

    private var pedidoPermissao: Intent? = null

    /**
     * A resposta da pergunta do Android chega como no aparelho (dispatchActivityResult da pergunta), não chamando
     * onRequestPermissionsResult à mão: assim a Activity libera a pergunta seguinte. Vazio = fechada sem resposta.
     */
    private fun responder(a: TvsActivity, permissoes: Array<String>, resultados: IntArray) {
        val dados = if (permissoes.isEmpty()) null else Intent()
            .putExtra("android.content.pm.extra.REQUEST_PERMISSIONS_NAMES", permissoes)
            .putExtra("android.content.pm.extra.REQUEST_PERMISSIONS_RESULTS", resultados)
        shadowOf(a).receiveResult(pedidoPermissao!!, if (dados == null) Activity.RESULT_CANCELED else Activity.RESULT_OK, dados)
        ShadowLooper.idleMainLooper()
    }

    @Test fun cameraNegadaUmaVezExplicaEDeixaTentarDeNovo() {
        val a = lista().get()
        val p = negarCamera(a)
        shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, true)
        responder(a, arrayOf(Manifest.permission.CAMERA), intArrayOf(PackageManager.PERMISSION_DENIED))
        val d = ultimoDialogo()
        assertEquals(s(R.string.cel_camera_negada), shadowOf(d).message.toString())
        assertEquals(s(R.string.cel_enviar_de_novo), d.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        apertar(d, AlertDialog.BUTTON_POSITIVE)
        assertNotSame("\"Tentar de novo\" pede a câmera outra vez", p, shadowOf(a).lastRequestedPermission)
        assertEquals(8, shadowOf(a).lastRequestedPermission.requestCode)
        assertEquals(PEDIR_PERMISSAO, proximoPedido(a)?.intent?.action)
        assertNull("ainda sem a câmera: o leitor não abre", proximoPedido(a))
    }

    @Test fun cameraBloqueadaLevaAosAjustesDoApp() {
        val a = lista().get()
        a.onWindowFocusChanged(true)   // o Android nega sem perguntar: o foco não sai da tela
        negarCamera(a)
        shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, false)
        responder(a, arrayOf(Manifest.permission.CAMERA), intArrayOf(PackageManager.PERMISSION_DENIED))
        val d = ultimoDialogo()
        assertEquals(s(R.string.cel_camera_bloqueada), shadowOf(d).message.toString())
        assertEquals(s(R.string.cel_abrir_ajustes), d.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        apertar(d, AlertDialog.BUTTON_POSITIVE)
        val ajustes = proximaTela(a) ?: error("os ajustes não abriram")
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ajustes.action)
        assertEquals(Uri.fromParts("package", app.packageName, null), ajustes.data)
    }

    @Test fun perguntaFechadaSemRespostaNaoInsiste() {
        val a = lista().get()
        negarCamera(a)
        responder(a, emptyArray(), IntArray(0))
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
        assertNull(proximaTela(a))
    }

    @Test fun cameraLiberadaAbreOLeitor() {
        val a = lista().get()
        negarCamera(a)
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        responder(a, arrayOf(Manifest.permission.CAMERA), intArrayOf(PackageManager.PERMISSION_GRANTED))
        val r = proximoPedido(a) ?: error("o leitor não abriu")
        assertEquals(QrScannerActivity::class.java.name, r.intent.component?.className)
        assertEquals(7, r.requestCode)
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
    }

    @Config(qualifiers = "pt")
    @Test fun cameraNegadaEmPortugues() {
        val a = lista().get()
        negarCamera(a)
        shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, true)
        responder(a, arrayOf(Manifest.permission.CAMERA), intArrayOf(PackageManager.PERMISSION_DENIED))
        val d = ultimoDialogo()
        assertEquals("O app precisa da câmera só para ler o código na tela da TV.", shadowOf(d).message.toString())
        assertEquals("Tentar de novo", d.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        d.dismiss()
        a.onWindowFocusChanged(true)   // daqui em diante o Android nega sem perguntar: o foco não sai
        negarCamera(a)
        shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, false)
        responder(a, arrayOf(Manifest.permission.CAMERA), intArrayOf(PackageManager.PERMISSION_DENIED))
        val b = ultimoDialogo()
        assertEquals("A câmera está bloqueada para este app. Abra os ajustes do app e permita a câmera.", shadowOf(b).message.toString())
        assertEquals("Abrir ajustes", b.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
    }
}
