package br.paulo.onetv.celular.telas

import android.app.NotificationManager
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.TextView
import br.paulo.onetv.celular.ApiTv
import br.paulo.onetv.celular.ControleActivity
import br.paulo.onetv.celular.ControleNotificacao
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.TransmitirRegras
import br.paulo.onetv.celular.Tvs
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * A camada de rede do app do celular contra um painel de mentira com TLS de verdade (03/12/2026, checklist 407-409, 412-413).
 * Porquê: tecla, texto, abrir app, enviar arquivo e transmitir só se provavam com um celular na mão. Aqui o ApiTv fala com um
 * servidor TLS em 127.0.0.1:8444 (a porta do painel) cujo certificado é o fixado no pareamento: confere o que a TV recebe
 * (cabeçalhos Origin e X-Painel, cookie, corpo, bytes do arquivo em fluxo) e o que o app faz com certificado trocado ou sem TV.
 * Roda no telas.yml (Robolectric: CookieManager e a Looper), em todo PR.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApiTvRedeTest {
    class Pedido(val linha: String, val cab: Map<String, String>, val corpo: ByteArray)

    private val pedidos = CopyOnWriteArrayList<Pedido>()
    private var servidor: SSLServerSocket? = null
    private var aceitador: Thread? = null
    private lateinit var cert: java.security.cert.X509Certificate
    private lateinit var tv: Pareamento.Tv
    /** O que a TV de mentira responde, por caminho (sem a consulta); o resto dá 404. */
    private val respostas = HashMap<String, Pair<Int, String>>()

    private fun keytool(vararg a: String) {
        val p = ProcessBuilder(listOf("keytool") + a).redirectErrorStream(true).start()
        val saida = p.inputStream.readBytes().toString(Charsets.UTF_8)
        assertEquals(saida, 0, p.waitFor())
    }

    @Before fun subir() {
        val dir = Files.createTempDirectory("apitv").toFile(); val f = File(dir, "k.p12")
        keytool("-genkeypair", "-keystore", f.path, "-storetype", "PKCS12", "-alias", "a", "-keyalg", "RSA", "-keysize", "2048",
            "-dname", "CN=tv", "-storepass", "changeit", "-validity", "2")
        val ks = KeyStore.getInstance("PKCS12").apply { f.inputStream().use { load(it, "changeit".toCharArray()) } }
        cert = ks.getCertificate("a") as java.security.cert.X509Certificate
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, "changeit".toCharArray()) }
        val ctx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
        val s = ctx.serverSocketFactory.createServerSocket(Pareamento.PORTA_HTTPS, 5, InetAddress.getByName("127.0.0.1")) as SSLServerSocket
        servidor = s
        aceitador = thread(isDaemon = true) {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (_: Exception) { break }
                runCatching { atender(c) }
            }
        }
        tv = Pareamento.Tv("Sala", "127.0.0.1", fp = Pareamento.impressao(cert.encoded))
        CookieManager.getInstance().setCookie("https://127.0.0.1:${Pareamento.PORTA_HTTPS}/", "painel=abc123")
    }

    @After fun descer() { runCatching { servidor?.close() } }

    private fun atender(c: java.net.Socket) = c.use {
        val ent = BufferedInputStream(c.getInputStream())
        fun linha(): String {
            val b = StringBuilder()
            while (true) { val x = ent.read(); if (x < 0 || x == '\n'.code) break; if (x != '\r'.code) b.append(x.toChar()) }
            return b.toString()
        }
        val primeira = linha()
        val cab = HashMap<String, String>()
        while (true) { val l = linha(); if (l.isEmpty()) break; cab[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim() }
        val tam = cab["content-length"]?.toIntOrNull() ?: 0
        val corpo = ByteArray(tam); var lido = 0
        while (lido < tam) { val n = ent.read(corpo, lido, tam - lido); if (n < 0) break; lido += n }
        pedidos += Pedido(primeira, cab, corpo)
        val caminho = primeira.split(' ')[1].substringBefore('?')
        val (cod, json) = respostas[caminho] ?: (404 to "{}")
        val b = json.toByteArray()
        c.getOutputStream().apply {
            write("HTTP/1.1 $cod X\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(b); flush()
        }
    }

    @Test fun teclaChegaComOsCabecalhosQueOPainelExigeECookie() {
        respostas["/api/tela/tecla"] = 200 to """{"ok":true}"""
        val r = ApiTv.tecla(tv, "ok")
        assertEquals(200, r.codigo)
        // Pode haver um pedido de sessão antes da tecla: o que vale é o da tecla.
        val p = pedidos.single { it.linha.startsWith("POST /api/tela/tecla") }
        assertEquals("POST /api/tela/tecla HTTP/1.1", p.linha)
        // O JDK do teste descarta "Origin" (cabeçalho restrito do HttpURLConnection); a pilha do Android o envia. Só confere o valor quando chega.
        p.cab["origin"]?.let { assertEquals("https://127.0.0.1:${Pareamento.PORTA_HTTPS}", it) }
        assertEquals("1", p.cab["x-painel"])
        assertTrue(p.cab["cookie"].orEmpty(), "painel=abc123" in p.cab["cookie"].orEmpty())
        assertEquals("ok", org.json.JSONObject(String(p.corpo)).getString("tecla"))
    }

    @Test fun textoViajaNoCorpoJson() {
        respostas["/api/tela/texto"] = 200 to "{}"
        assertEquals(200, ApiTv.texto(tv, "olá, \"TV\"").codigo)
        assertEquals("olá, \"TV\"", org.json.JSONObject(String(pedidos.single().corpo, Charsets.UTF_8)).getString("texto"))
    }

    @Test fun abrirAppUsaARotaDoPainel() {
        respostas["/api/apps/com.netflix.ninja/abrir"] = 200 to "{}"
        assertEquals(200, ApiTv.chamar(tv, "POST", "/api/apps/com.netflix.ninja/abrir").codigo)
        assertEquals("POST /api/apps/com.netflix.ninja/abrir HTTP/1.1", pedidos.single().linha)
    }

    @Test fun arquivoVaiEmFluxoComOTamanhoExatoEAsPastasCodificadas() {
        respostas["/api/arquivos/enviar"] = 200 to """{"ok":true}"""
        val dados = ByteArray(300_000) { (it % 251).toByte() }
        var ultimo = 0L
        val r = ApiTv.enviar(tv, "Movies", "Viagem à praia & sol.mp4", dados.size.toLong(), ByteArrayInputStream(dados)) { ultimo = it }
        assertEquals(200, r.codigo)
        val p = pedidos.single()
        assertTrue(p.linha, p.linha.startsWith("POST /api/arquivos/enviar?pasta=Movies&nome=Viagem+%C3%A0+praia+%26+sol.mp4 "))
        assertEquals(dados.size.toString(), p.cab["content-length"])
        assertEquals("application/octet-stream", p.cab["content-type"])
        assertArrayEquals(dados, p.corpo)
        assertEquals(dados.size.toLong(), ultimo)
    }

    @Test fun certificadoTrocadoNaoEnviaNada() {
        respostas["/api/tela/tecla"] = 200 to "{}"
        val outra = tv.copy(fp = "0".repeat(64))
        assertEquals(ApiTv.CERTIFICADO_TROCOU, ApiTv.tecla(outra, "ok").codigo)
        assertTrue("nenhum pedido pode chegar a quem não é a TV", pedidos.isEmpty())
    }

    @Test fun semFixacaoDoQrONativoNemTenta() {
        assertEquals(0, ApiTv.tecla(tv.copy(fp = ""), "ok").codigo)
        assertTrue(pedidos.isEmpty())
    }

    @Test fun tvDesligadaDaCodigoZero() {
        servidor!!.close()
        aceitador!!.join(5_000)   // close() volta antes de o accept() soltar a porta: o pedido ainda era atendido (404 no CI, 21/12/2026)
        assertEquals(0, ApiTv.tecla(tv, "ok").codigo)
    }

    @Test fun sessaoVencidaVira401() {
        respostas["/api/tela/tecla"] = 401 to """{"erro":"entre"}"""
        assertEquals(401, ApiTv.tecla(tv, "ok").codigo)
    }

    // O fluxo do "Transmitir para outra TV" inteiro, ponta a ponta com as regras (PanelCast responde assim)
    @Test fun transmitirProcuraEnviaEParaPelasRotasDoPanelCast() {
        respostas["/api/cast/aparelhos"] = 200 to """{"aparelhos":[{"id":"abc 1","nome":"Quarto","modelo":"Chromecast"}]}"""
        respostas["/api/cast/enviar"] = 200 to """{"ok":true}"""
        respostas["/api/cast/estado"] = 200 to """{"transmitindo":true,"destino":"Quarto","situacao":"tocando"}"""
        respostas["/api/cast/parar"] = 200 to """{"ok":true}"""
        val ap = TransmitirRegras.aparelhos(ApiTv.chamar(tv, "GET", TransmitirRegras.APARELHOS).json).single()
        assertEquals("Quarto", ap.nome)
        assertEquals(TransmitirRegras.Envio.OK, TransmitirRegras.envio(ApiTv.chamar(tv, "POST", TransmitirRegras.caminhoEnviar(ap.id)).codigo))
        assertTrue(pedidos.last().linha, pedidos.last().linha.startsWith("POST /api/cast/enviar?de=agora&aparelho=abc+1 "))
        val e = TransmitirRegras.estado(ApiTv.chamar(tv, "GET", TransmitirRegras.ESTADO).json)
        assertEquals(TransmitirRegras.Situacao.TOCANDO, e.situacao); assertEquals("Quarto", e.destino)
        assertEquals(200, ApiTv.chamar(tv, "POST", TransmitirRegras.PARAR).codigo)
        assertFalse(pedidos.any { "foto" in it.linha })
    }

    @Test fun transmitirSemNadaTocandoVira409Legivel() {
        respostas["/api/cast/enviar"] = 409 to """{"erro":"nada está tocando para transmitir"}"""
        assertEquals(TransmitirRegras.Envio.NADA_TOCANDO,
            TransmitirRegras.envio(ApiTv.chamar(tv, "POST", TransmitirRegras.caminhoEnviar("x")).codigo))
    }

    private fun textos(v: View): List<String> =
        if (v is ViewGroup) (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else listOfNotNull((v as? TextView)?.takeIf { it.visibility == View.VISIBLE }?.text?.toString())

    /** Prova no emulador (24/12/2026): depois do 1º QR a tela e a notificação ficavam "TV", e os 3 botões tinham o mesmo ícone. */
    @Test fun nomeQueATvDizChegaAoTituloEANotificacaoNaHoraECadaBotaoTemSeuDesenho() {
        respostas["/api/estado"] = 200 to """{"logado":true,"aparelho":"Sala de teste"}"""
        val app = RuntimeEnvironment.getApplication()
        val nova = tv.copy(nome = "TV")
        Tvs.guardar(app, nova)
        val tela = Robolectric.buildActivity(ControleActivity::class.java, Intent(app, ControleActivity::class.java).putExtra("chave", Pareamento.chave(nova))).setup()
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        fun titulo() = nm.getNotification(ControleNotificacao.ID)?.extras?.getCharSequence("android.title")?.toString()
        val fim = System.currentTimeMillis() + 15_000
        while (titulo() != "Sala de teste" && System.currentTimeMillis() < fim) { ShadowLooper.idleMainLooper(); Thread.sleep(50) }
        assertEquals("Sala de teste", titulo())
        val naTela = textos(tela.get().window.decorView)
        assertTrue(naTela.toString(), "Sala de teste" in naTela)
        assertEquals(listOf(R.drawable.ic_vol_menos, R.drawable.ic_tocar_pausar, R.drawable.ic_vol_mais),
            nm.getNotification(ControleNotificacao.ID).actions.map { it.getIcon().resId })
        tela.pause().destroy()
    }
}
