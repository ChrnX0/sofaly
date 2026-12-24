package br.paulo.onetv.celular.fluxos

import br.paulo.onetv.celular.Pareamento
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import javax.net.ssl.SSLServerSocket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.security.auth.x500.X500Principal
import org.robolectric.shadows.ShadowLooper

/**
 * Uma TV de mentira para os testes de fluxo do celular (03/12/2026): o https do painel em 127.0.0.1:8444 (o ApiTv usa
 * sempre Pareamento.PORTA_HTTPS), com um certificado próprio gerado na hora. [fp] é a impressão dele, a mesma que a TV
 * põe no QR: a TV salva com ip 127.0.0.1 e esse fp passa pela fixação de verdade do app.
 * Guarda cada pedido (método, caminho com a consulta, cabeçalhos em minúsculas, corpo) e responde o JSON combinado
 * por caminho (sem combinação: 404). [parar] no @After.
 */
class TvFalsa(porta: Int = Pareamento.PORTA_HTTPS) {
    data class Pedido(val metodo: String, val caminho: String, val cabecalhos: Map<String, String>, val corpo: String)

    val pedidos = CopyOnWriteArrayList<Pedido>()
    private val respostas = ConcurrentHashMap<String, Pair<Int, String>>()
    /** Cabeçalhos a mais por caminho (Set-Cookie do /api/aparelho/entrar, checklist 406). */
    private val extras = ConcurrentHashMap<String, Map<String, String>>()
    /** Respostas que não são JSON (a capa do que toca). */
    private val binarios = ConcurrentHashMap<String, ByteArray>()
    val fp: String
    /** O certificado do https (o mesmo do fp): o WebView o entrega ao onReceivedSslError (checklist 406). */
    val certificado: java.security.cert.X509Certificate
    private val servidor: SSLServerSocket
    private val threads = Executors.newCachedThreadPool()
    private val porteiro: Thread

    init {
        val par = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        @Suppress("DEPRECATION")
        val cert = org.bouncycastle.x509.X509V3CertificateGenerator().apply {
            setSerialNumber(BigInteger.valueOf(System.nanoTime()))
            setIssuerDN(X500Principal("CN=tv"))
            setSubjectDN(X500Principal("CN=tv"))
            setNotBefore(Date(System.currentTimeMillis() - 60_000))
            setNotAfter(Date(System.currentTimeMillis() + 86_400_000))
            setPublicKey(par.public)
            setSignatureAlgorithm("SHA256WithRSAEncryption")
        }.generate(par.private)
        fp = Pareamento.impressao(cert.encoded)
        certificado = cert
        val senha = "teste".toCharArray()
        val loja = KeyStore.getInstance("PKCS12").apply { load(null); setKeyEntry("tv", par.private, senha, arrayOf(cert)) }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(loja, senha) }
        val tls = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
        // Servidor https mínimo (o android.jar do teste não traz o com.sun.net.httpserver): uma conexão por pedido.
        servidor = (tls.serverSocketFactory.createServerSocket() as SSLServerSocket).apply {
            reuseAddress = true
            bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), porta))
        }
        porteiro = Thread({
            while (!servidor.isClosed) {
                val s = runCatching { servidor.accept() }.getOrNull() ?: continue
                threads.execute { runCatching { atender(s) }; runCatching { s.close() } }
            }
        }, "TvFalsa").apply { isDaemon = true; start() }
    }

    private fun atender(s: java.net.Socket) {
        s.soTimeout = 5_000
        val ent = java.io.BufferedInputStream(s.getInputStream())
        fun linha(): String {
            val b = java.io.ByteArrayOutputStream()
            while (true) {
                val c = ent.read()
                if (c < 0 || c == '\n'.code) break
                if (c != '\r'.code) b.write(c)
            }
            return b.toString(Charsets.UTF_8)
        }
        val (metodo, caminho) = linha().split(' ').let { it[0] to it.getOrElse(1) { "/" } }
        val cab = linkedMapOf<String, String>()
        while (true) {
            val l = linha()
            if (l.isEmpty()) break
            cab[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim()
        }
        val tam = cab["content-length"]?.toIntOrNull() ?: 0
        val corpo = ByteArray(tam).also { var n = 0; while (n < tam) { val r = ent.read(it, n, tam - n); if (r < 0) break; n += r } }
        pedidos += Pedido(metodo, caminho, cab, corpo.toString(Charsets.UTF_8))
        if (atrasoMs > 0) Thread.sleep(atrasoMs)
        atrasoDe[caminho.substringBefore('?')]?.let { Thread.sleep(it) }
        // Resposta perdida no caminho: recebeu tudo e desligou sem responder.
        falharDepoisDe[caminho.substringBefore('?')]?.let { if (vezes.merge(caminho.substringBefore('?'), 1, Int::plus)!! > it) return }
        val (codigo, json) = respostas[caminho.substringBefore('?')] ?: (404 to """{"erro":"nao_achado"}""")
        val b = binarios[caminho.substringBefore('?')]?.takeIf { codigo == 200 } ?: json.toByteArray()
        val saida = s.getOutputStream()
        val mais = extras[caminho.substringBefore('?')].orEmpty().entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
        saida.write(("HTTP/1.1 $codigo X\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\n" + mais +
            "Connection: close\r\n\r\n").toByteArray())
        saida.write(b); saida.flush()
    }

    /** Demora de cada resposta, para o teste ver um pedido ainda no ar quando acaba. */
    @Volatile var atrasoMs = 0L
    /** Demora só de um caminho (os outros respondem na hora). */
    val atrasoDe = ConcurrentHashMap<String, Long>()

    /** Depois de N respostas a este caminho, a TV recebe e desliga sem responder. */
    val falharDepoisDe = ConcurrentHashMap<String, Int>()
    private val vezes = ConcurrentHashMap<String, Int>()

    /** Resposta combinada para um caminho (sem a consulta). */
    fun responder(caminho: String, json: String, codigo: Int = 200, cabecalhos: Map<String, String> = emptyMap()) {
        respostas[caminho] = codigo to json
        extras[caminho] = cabecalhos
        binarios.remove(caminho)
    }

    /** Resposta 200 com bytes crus (uma imagem). */
    fun responderBytes(caminho: String, bytes: ByteArray) { responder(caminho, ""); binarios[caminho] = bytes }

    /**
     * A ordem importa: fecha a porta, espera quem aceita conexões sair e só então encerra o pool. Uma conexão aceita na
     * hora do fechamento ainda ia para o pool já encerrado (RejectedExecutionException na thread "TvFalsa", que o
     * TvCaiNoMeioTest contava como queda do app: build 50924644020, 21/12/2026).
     */
    fun parar() {
        runCatching { servidor.close() }
        porteiro.join()
        threads.shutdownNow()
    }

    companion object {
        /**
         * Espera as threads "ApiTv" (ApiTv.emSegundoPlano) que o teste deixou no ar e roda o que elas puseram na fila da
         * tela, ainda com o app de pé. Sem isso, a resposta de um pedido do teste anterior (ex.: a pergunta de 2 s da
         * ControleActivity) chegava depois do fim do teste e o Robolectric a rodava ao montar o PRÓXIMO teste, antes de
         * existir ActivityThread: NPE em ShadowActivityThread.currentApplication, culpando um teste inocente
         * (FullPanelTest.reentersWithDeviceKey na main, 07/12/2026; 1 em 10 rodadas aqui). Chamar no @After, antes de
         * parar a TvFalsa (o pedido em curso ainda tem resposta).
         */
        fun drenar(ms: Long = 15_000) {
            val fim = System.currentTimeMillis() + ms
            while (true) {
                val vivas = Thread.getAllStackTraces().keys.filter { it.name == "ApiTv" && it.isAlive }
                if (vivas.isEmpty() || System.currentTimeMillis() >= fim) break
                ShadowLooper.idleMainLooper()
                vivas.forEach { it.join(50) }
            }
            ShadowLooper.idleMainLooper()
        }

        /**
         * O ApiTv usa threads de verdade e a tela recebe a resposta pela fila da thread principal (pausada no
         * Robolectric): roda a fila até [condicao] valer, no máximo [ms].
         */
        fun esperar(ms: Long = 5_000, condicao: () -> Boolean): Boolean {
            val fim = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < fim) {
                ShadowLooper.idleMainLooper()
                if (condicao()) return true
                Thread.sleep(20)
            }
            ShadowLooper.idleMainLooper()
            return condicao()
        }
    }
}
