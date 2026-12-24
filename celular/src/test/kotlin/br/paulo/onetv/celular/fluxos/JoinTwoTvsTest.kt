package br.paulo.onetv.celular.fluxos

import android.app.Activity
import android.app.AlertDialog
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.RelayCelular
import br.paulo.onetv.celular.Tvs
import br.paulo.onetv.celular.TvsActivity
import br.paulo.tvlauncher.relay.RelayCrypto
import br.paulo.tvlauncher.relay.RelayEnvelope
import br.paulo.tvlauncher.relay.RelayHouses
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.Security
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

/**
 * Checklist do app do celular, item 415 (03/12/2026): "Ligar duas TVs para Assistir junto" de ponta a ponta. A
 * TvsActivity de verdade (botão, lista de escolha, aviso do resultado) e o RelayCelular de verdade (identidade cifrada
 * pelo chaveiro, envelope cifrado, assinatura X-Sofaly-*), com um relay de mentira em 127.0.0.1 no lugar do
 * api.sofaly.tv (RelayCelular.server). Cada TV de mentira tem as suas chaves do relay: o teste abre o envelope que
 * chegou com a chave privada dela, como a TV faria (RelayTv.tratar -> RelayCasas.doCelular).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class JoinTwoTvsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)
    private lateinit var relay: FakeRelay

    /** Uma TV salva com as chaves do relay que ela mandaria pelo POST /api/relay/parear (a privada fica com o teste). */
    private class TvComRelay(val tv: Pareamento.Tv, val id: String, val xPriv: ByteArray)

    @Before fun preparar() {
        FakeKeystore.install()
        TvsActivity.esquecerAvisoPendente()
        RelayCelular.resetCacheForTest()
        relay = FakeRelay()
        RelayCelular.server = "http://127.0.0.1:${relay.port}"
    }

    @After fun parar() {
        TvFalsa.drenar()
        TvsActivity.esquecerAvisoPendente()
        relay.stop()
        RelayCelular.server = "https://api.sofaly.tv"
        RelayCelular.resetCacheForTest()
        FakeKeystore.install()
    }

    // ------------------------------------------------------------------ ajudas

    private fun comRelay(nome: String, ip: String, id: String, casa: String = "", relayId: String? = null): TvComRelay {
        val tv = Pareamento.Tv(nome, ip, id.repeat(64 / id.length).take(64), "", id, casa)
        Tvs.guardar(app, tv)
        val xPriv = RelayCrypto.aleatorios(32)
        val rid = relayId ?: RelayCrypto.idDe(RelayCrypto.edPublica(RelayCrypto.aleatorios(32)))
        assertTrue(RelayCelular.guardar(app, tv, JSONObject().put("id", rid).put("x", RelayCrypto.b64url(RelayCrypto.xPublica(xPriv)))))
        return TvComRelay(tv, rid, xPriv)
    }

    private fun semRelay(nome: String, ip: String, id: String) = Pareamento.Tv(nome, ip, "e".repeat(64), "", id, "").also { Tvs.guardar(app, it) }

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun botao(a: Activity): TextView? = textos(a.window.decorView).firstOrNull { it.text.toString() == s(R.string.cel_juntar_tvs) }

    private fun abrirLista() = Robolectric.buildActivity(TvsActivity::class.java).setup()

    private fun ultimo(): AlertDialog = ShadowAlertDialog.getLatestAlertDialog() ?: error("nenhum diálogo")

    /** Toca no botão e devolve a lista de escolha (título conferido). */
    private fun abrirEscolha(a: Activity): AlertDialog {
        val b = botao(a) ?: error("sem o botão ${s(R.string.cel_juntar_tvs)}")
        assertTrue(b.performClick())
        ShadowLooper.idleMainLooper()
        val d = ultimo()
        assertTrue(d.isShowing)
        assertEquals(s(R.string.cel_juntar_tvs), org.robolectric.Shadows.shadowOf(d).title.toString())
        return d
    }

    private fun itens(d: AlertDialog): List<String> = (0 until d.listView.adapter.count).map { d.listView.adapter.getItem(it).toString() }

    private fun marcar(d: AlertDialog, vararg nomes: String) {
        val l = itens(d)
        for (n in nomes) {
            val i = l.indexOf(n).also { assertTrue("\"$n\" não está na lista $l", it >= 0) }
            d.listView.performItemClick(d.listView.adapter.getView(i, null, d.listView), i, i.toLong())
        }
        ShadowLooper.idleMainLooper()
    }

    /** As duas marcadas na ordem da lista (a lista salva põe a TV mais nova em cima): a ordem do aviso e dos envios. */
    private fun ordem(d: AlertDialog, a: String, b: String): Pair<String, String> =
        itens(d).let { l -> if (l.indexOf(a) < l.indexOf(b)) a to b else b to a }

    private fun pronto(d: AlertDialog, a: String, b: String) = ordem(d, a, b).let { s(R.string.cel_juntar_pronto, it.first, it.second) }
    private fun falhou(d: AlertDialog, a: String, b: String) = ordem(d, a, b).let { s(R.string.cel_juntar_falhou, it.first, it.second) }

    private fun ligar(d: AlertDialog) { d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); ShadowLooper.idleMainLooper() }

    private fun mensagem(d: AlertDialog): String? = org.robolectric.Shadows.shadowOf(d).message?.toString()

    /** Espera o aviso do resultado (um diálogo novo, com mensagem). */
    private fun esperarAviso(antes: AlertDialog): String {
        assertTrue("o aviso do resultado não veio", TvFalsa.esperar(10_000) { ShadowAlertDialog.getLatestAlertDialog() !== antes })
        return mensagem(ultimo()) ?: error("aviso sem texto")
    }

    /** Confere um envelope que chegou ao relay para [destino]: rota, cabeçalhos, assinatura e o que a TV lê dentro. */
    private fun conferir(p: FakeRelay.Request, destino: TvComRelay): RelayHouses.Casa {
        val caminho = "/v1/envelope/${destino.id}"
        assertEquals("POST", p.method)
        assertEquals(caminho, p.path)
        assertEquals("application/octet-stream", p.headers["content-type"])
        assertEquals(p.body.size.toString(), p.headers["content-length"])
        val eu = RelayCelular.eu(app)!!
        val edPub = RelayCrypto.edPublica(eu.ed)
        assertEquals(RelayCrypto.b64url(edPub), p.headers["x-sofaly-key"])
        val hora = p.headers["x-sofaly-time"]!!.toLong()
        assertTrue("hora fora da folga: $hora", kotlin.math.abs(System.currentTimeMillis() / 1000 - hora) <= 60)
        assertTrue("assinatura não confere", RelayCrypto.edConferir(edPub,
            RelayCrypto.textoAssinado("POST", caminho, hora, p.body, p.headers["x-sofaly-nonce"]), RelayCrypto.deB64url(p.headers["x-sofaly-signature"]!!)))
        // A TV abre com a chave dela e a X25519 do celular (que ela guardou ao parear com o PIN).
        val xCelular = RelayCrypto.xPublica(eu.x)
        val aberto = RelayEnvelope.abrir(destino.id, destino.xPriv, p.body, System.currentTimeMillis()) { if (it == eu.id) xCelular else null }
        assertNotNull("a TV não abre o envelope", aberto)
        assertEquals(eu.id, aberto!!.remetente)
        return RelayHouses.lerCasa(aberto.mensagem) ?: error("não é uma apresentação de casa: ${aberto.mensagem.tipo}")
    }

    // ------------------------------------------------------------------ o botão

    @Test fun botaoSoComDuasTvsQueOCelularAlcancaPeloRelay() {
        assertNull("sem TVs", botao(abrirLista().get()))
        semRelay("Quarto", "192.168.0.30", "cccc0003")
        comRelay("Sala", "192.168.0.10", "aaaa0001")
        assertNull("uma TV com relay só", botao(abrirLista().get()))
        comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia")
        val a = abrirLista().get()
        val b = botao(a)
        assertNotNull("duas TVs com relay: o botão aparece", b)
        assertTrue(b!!.isShown); assertTrue(b.isEnabled); assertTrue(b.hasOnClickListeners())
        // A do quarto não tem chave do relay: não entra na escolha.
        assertEquals(setOf("Sala", "Praia"), itens(abrirEscolha(a)).toSet())
    }

    @Test fun aMesmaTvSalvaDuasVezesNaoContaComoDuas() {
        // Duas entradas com o mesmo id do relay são a mesma TV: o botão levaria a um "confira a internet" que mente.
        val sala = comRelay("Sala", "192.168.0.10", "aaaa0001")
        comRelay("Sala antiga", "192.168.0.11", "aaaa0009", relayId = sala.id)
        assertNull(botao(abrirLista().get()))
        comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia")
        assertEquals("cada TV uma vez", 2, itens(abrirEscolha(abrirLista().get())).size)
    }

    // ------------------------------------------------------------------ a escolha

    @Test fun escolherUmaSoPedeDuasENaoMandaNada() {
        comRelay("Sala", "192.168.0.10", "aaaa0001")
        comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia")
        comRelay("Mãe", "10.0.1.20", "dddd0004", casa = "Mãe")
        val a = abrirLista().get()
        val d = abrirEscolha(a)
        assertEquals(setOf("Sala", "Praia", "Mãe"), itens(d).toSet())
        assertEquals(s(R.string.cel_juntar_ligar), d.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        marcar(d, "Sala")
        ligar(d)
        assertEquals(s(R.string.cel_juntar_duas), mensagem(ultimo()))
        // Três marcadas também não.
        val d2 = abrirEscolha(a)
        marcar(d2, "Sala", "Praia", "Mãe")
        ligar(d2)
        assertEquals(s(R.string.cel_juntar_duas), mensagem(ultimo()))
        Thread.sleep(300)
        assertTrue("nada foi ao relay: ${relay.requests}", relay.requests.isEmpty())
    }

    @Test fun cancelarNaoMandaNada() {
        comRelay("Sala", "192.168.0.10", "aaaa0001")
        comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia")
        val d = abrirEscolha(abrirLista().get())
        marcar(d, "Sala", "Praia")
        d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); ShadowLooper.idleMainLooper()
        assertFalse(d.isShowing)
        assertTrue("nenhum aviso depois de cancelar", ShadowAlertDialog.getLatestAlertDialog() === d)
        Thread.sleep(300)
        assertTrue(relay.requests.isEmpty())
    }

    // ------------------------------------------------------------------ deu certo

    @Test fun ligaAsDuasCadaUmaRecebeAOutraCifradaEAssinada() {
        val sala = comRelay("Sala", "192.168.0.10", "aaaa0001")
        val praia = comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia")
        val d = abrirEscolha(abrirLista().get())
        marcar(d, "Sala", "Praia")
        ligar(d)
        assertEquals(pronto(d, "Sala", "Praia"), esperarAviso(d))
        assertEquals(2, relay.requests.size)
        val paraSala = relay.requests.single { it.path.endsWith(sala.id) }
        val paraPraia = relay.requests.single { it.path.endsWith(praia.id) }
        val salaLe = conferir(paraSala, sala)
        assertEquals(praia.id, salaLe.id); assertEquals("Praia", salaLe.nome)
        assertTrue(salaLe.xPub.contentEquals(RelayCrypto.xPublica(praia.xPriv)))
        val praiaLe = conferir(paraPraia, praia)
        assertEquals(sala.id, praiaLe.id); assertEquals("Sala", praiaLe.nome)
        assertTrue(praiaLe.xPub.contentEquals(RelayCrypto.xPublica(sala.xPriv)))
    }

    @Test fun tvSemNomeApareceEVaiPeloIp() {
        val semNome = comRelay("", "192.168.0.10", "aaaa0001")
        val praia = comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia")
        val d = abrirEscolha(abrirLista().get())
        assertEquals(setOf("192.168.0.10", "Praia"), itens(d).toSet())
        marcar(d, "192.168.0.10", "Praia")
        ligar(d)
        assertEquals(pronto(d, "192.168.0.10", "Praia"), esperarAviso(d))
        // A Praia passa a conhecer a outra pelo mesmo nome que a pessoa viu na lista (não por um "TV" genérico).
        assertEquals("192.168.0.10", conferir(relay.requests.single { it.path.endsWith(praia.id) }, praia).nome)
        assertEquals("Praia", conferir(relay.requests.single { it.path.endsWith(semNome.id) }, semNome).nome)
    }

    @Test fun nomesIguaisEmCasasDiferentesDaoParaDistinguir() {
        // O caso de uso é justamente TVs de casas diferentes, e elas costumam ter o mesmo nome ("Sala", "Chromecast").
        val casa = comRelay("Sala", "192.168.1.50", "aaaa0001")
        val praia = comRelay("Sala", "192.168.1.50", "bbbb0002", casa = "Praia")
        assertEquals(2, Tvs.lista(app).size)
        val d = abrirEscolha(abrirLista().get())
        val l = itens(d)
        assertEquals("cada linha diferente: $l", 2, l.distinct().size)
        val daCasa = "Sala (${s(R.string.cel_casa_padrao)})"
        val daPraia = "Sala (Praia)"
        assertEquals(setOf(daCasa, daPraia), l.toSet())
        marcar(d, daCasa, daPraia)
        ligar(d)
        assertEquals(pronto(d, daCasa, daPraia), esperarAviso(d))
        assertEquals(daPraia, conferir(relay.requests.single { it.path.endsWith(casa.id) }, casa).nome)
        assertEquals(daCasa, conferir(relay.requests.single { it.path.endsWith(praia.id) }, praia).nome)
    }

    // ------------------------------------------------------------------ não deu certo

    @Test fun relayRecusaASegundaDizQueNaoDeu() {
        val tvs = listOf(comRelay("Sala", "192.168.0.10", "aaaa0001"), comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia"))
        val d = abrirEscolha(abrirLista().get())
        val (primeira, segunda) = ordem(d, "Sala", "Praia").toList().map { n -> tvs.single { it.tv.nome == n } }
        relay.answer("/v1/envelope/${segunda.id}", 500)
        marcar(d, "Sala", "Praia")
        ligar(d)
        assertEquals(falhou(d, "Sala", "Praia"), esperarAviso(d))
        // Meio feito: a primeira já conhece a segunda, a segunda não. Tentar de novo manda as duas outra vez (a TV só
        // regrava a mesma casa, RelayTv.parear), então o aviso "tente de novo" é verdade.
        assertEquals(listOf("/v1/envelope/${primeira.id}", "/v1/envelope/${segunda.id}"), relay.requests.map { it.path })
        relay.answer("/v1/envelope/${segunda.id}", 201)
        val d2 = abrirEscolha(abrirLista().get())
        marcar(d2, "Sala", "Praia")
        ligar(d2)
        assertEquals(pronto(d2, "Sala", "Praia"), esperarAviso(d2))
        assertEquals(4, relay.requests.size)
    }

    @Test fun relayForaDoArDizQueNaoDeu() {
        comRelay("Sala", "192.168.0.10", "aaaa0001")
        comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia")
        relay.stop()   // ninguém escuta na porta: conexão recusada
        val d = abrirEscolha(abrirLista().get())
        marcar(d, "Sala", "Praia")
        ligar(d)
        assertEquals(falhou(d, "Sala", "Praia"), esperarAviso(d))
    }

    @Test fun relayRespondendo200NaoContaComoGuardado() {
        // Só o 201 (guardado na caixa) vale: um 200 de um portal de Wi-Fi ou proxy não é o relay.
        val tvs = listOf(comRelay("Sala", "192.168.0.10", "aaaa0001"), comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia"))
        val d = abrirEscolha(abrirLista().get())
        val primeira = tvs.single { it.tv.nome == ordem(d, "Sala", "Praia").first }
        relay.answer("/v1/envelope/${primeira.id}", 200)
        marcar(d, "Sala", "Praia")
        ligar(d)
        assertEquals(falhou(d, "Sala", "Praia"), esperarAviso(d))
        assertEquals("parou na primeira", 1, relay.requests.size)
    }

    @Test fun semIdentidadeDoCelularNaoMandaNada() {
        comRelay("Sala", "192.168.0.10", "aaaa0001")
        comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia")
        // Chaveiro quebrado: o celular não consegue criar nem ler a identidade dele.
        Security.removeProvider("AndroidKeyStore")
        RelayCelular.resetCacheForTest()
        try {
            val d = abrirEscolha(abrirLista().get())
            marcar(d, "Sala", "Praia")
            ligar(d)
            assertEquals(falhou(d, "Sala", "Praia"), esperarAviso(d))
            assertTrue(relay.requests.isEmpty())
        } finally { FakeKeystore.install() }
    }

    @Test fun telaFechadaAntesDaRespostaNaoQuebra() {
        comRelay("Sala", "192.168.0.10", "aaaa0001")
        comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia")
        val segura = CountDownLatch(1)
        relay.hold = segura
        val c = abrirLista()
        val d = abrirEscolha(c.get())
        marcar(d, "Sala", "Praia")
        ligar(d)
        assertTrue(TvFalsa.esperar { relay.requests.isNotEmpty() })
        c.pause().stop().destroy()
        segura.countDown()
        assertTrue(TvFalsa.esperar(10_000) { relay.requests.size == 2 && relay.answered.get() == 2 })
        Thread.sleep(200)
        ShadowLooper.idleMainLooper()
        assertTrue("nenhum aviso numa tela destruída", ShadowAlertDialog.getLatestAlertDialog() === d)
    }

    @Test fun girarATelaComOPedidoNoArNaoPerdeOResultado() {
        // Caça 09/12/2026: o aviso era dado à Activity antiga (destruída) e descartado; a pessoa nunca sabia se ligou.
        comRelay("Sala", "192.168.0.10", "aaaa0001")
        comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia")
        val segura = CountDownLatch(1)
        relay.hold = segura
        val c = abrirLista()
        val d = abrirEscolha(c.get())
        marcar(d, "Sala", "Praia")
        val esperado = pronto(d, "Sala", "Praia")
        ligar(d)
        assertTrue(TvFalsa.esperar { relay.requests.isNotEmpty() })
        c.recreate()
        ShadowLooper.idleMainLooper()
        segura.countDown()
        assertTrue(TvFalsa.esperar(10_000) { relay.requests.size == 2 && relay.answered.get() == 2 })
        assertTrue("o aviso do resultado não chegou à tela nova", TvFalsa.esperar(10_000) {
            ShadowLooper.idleMainLooper(); ShadowAlertDialog.getLatestAlertDialog()?.let { it !== d && mensagem(it) == esperado } == true
        })
    }

    @Test fun girarATelaFechaOsDialogosAbertosSemVazarJanela() {
        comRelay("Sala", "192.168.0.10", "aaaa0001")
        comRelay("Praia", "10.0.0.20", "bbbb0002", casa = "Praia")
        val c = abrirLista()
        val d = abrirEscolha(c.get())
        assertTrue(d.isShowing)
        c.recreate()
        ShadowLooper.idleMainLooper()
        assertFalse("o diálogo da tela antiga ficou aberto", d.isShowing)
    }
}

/**
 * O api.sofaly.tv de mentira: http puro em 127.0.0.1 (o android.jar do teste não traz o com.sun.net.httpserver), uma
 * conexão por pedido. Guarda método, caminho, cabeçalhos (minúsculas) e corpo em bytes; responde 201 ou o combinado.
 */
class FakeRelay {
    class Request(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray)

    val requests = CopyOnWriteArrayList<Request>()
    val answered = java.util.concurrent.atomic.AtomicInteger()
    private val status = ConcurrentHashMap<String, Int>()
    @Volatile var hold: CountDownLatch? = null
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val port = socket.localPort
    private val pool = Executors.newCachedThreadPool()

    private val doorman = Thread({
        while (!socket.isClosed) {
            val s = runCatching { socket.accept() }.getOrNull() ?: continue
            pool.execute { runCatching { serve(s) }; runCatching { s.close() } }
        }
    }, "FakeRelay").apply { isDaemon = true; start() }

    fun answer(path: String, code: Int) { status[path] = code }

    private fun serve(s: Socket) {
        s.soTimeout = 10_000
        val inp = java.io.BufferedInputStream(s.getInputStream())
        fun line(): String {
            val b = java.io.ByteArrayOutputStream()
            while (true) {
                val c = inp.read()
                if (c < 0 || c == '\n'.code) break
                if (c != '\r'.code) b.write(c)
            }
            return b.toString(Charsets.UTF_8)
        }
        val (method, path) = line().split(' ').let { it[0] to it.getOrElse(1) { "/" } }
        val h = linkedMapOf<String, String>()
        while (true) {
            val l = line()
            if (l.isEmpty()) break
            h[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim()
        }
        val n = h["content-length"]?.toIntOrNull() ?: 0
        val body = ByteArray(n).also { var k = 0; while (k < n) { val r = inp.read(it, k, n - k); if (r < 0) break; k += r } }
        requests += Request(method, path, h, body)
        hold?.await(10, TimeUnit.SECONDS)
        val code = status[path] ?: 201
        val out = """{"ok":true}""".toByteArray()
        s.getOutputStream().apply {
            write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(out); flush()
        }
        answered.incrementAndGet()
    }

    /** Mesma ordem da TvFalsa.parar: quem aceita conexões sai antes de o pool encerrar (senão, RejectedExecutionException). */
    fun stop() { runCatching { socket.close() }; doorman.join(); pool.shutdownNow() }
}
