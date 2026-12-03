package br.paulo.tvlauncher.cast

import java.io.BufferedInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * Conexão TLS (porta 8009) com UM aparelho Cast: quadros, batimento e fim de conexão.
 * Porquê: o aparelho usa certificado AUTOASSINADO; a verificação normal recusa e o projeto proíbe desligá-la.
 * Para quê: conversar com Chromecast sem enfraquecer o TLS.
 * Como: certificado FIXADO por aparelho (mesmo padrão do roteador UniFi): na primeira conexão, que o dono pediu
 * escolhendo o aparelho pelo nome, guarda a impressão digital (SHA-256); depois só aceita aquele certificado, byte a
 * byte. Outro aparelho se passando por ele, ou certificado trocado, é recusado antes de qualquer mensagem.
 * Batimento: o aparelho derruba quem fica "mais que poucos segundos" sem PING/PONG (PROTOCOL.md do gcast; sem número
 * oficial), então mandamos PING a cada [pingMs] e damos a conexão por morta se nada chega em [silenceMs].
 * Liga com: [CastWire] (quadros), [CastSession] (via [CastRunner]).
 */
interface CastPins {
    fun get(deviceId: String): String?
    fun put(deviceId: String, fingerprint: String)
}

class MemoryCastPins : CastPins {
    private val m = java.util.concurrent.ConcurrentHashMap<String, String>()
    override fun get(deviceId: String) = m[deviceId]
    override fun put(deviceId: String, fingerprint: String) { m[deviceId] = fingerprint }
}

interface CastLink {
    fun send(m: CastMessage)
    fun close()
}

class CastConnection(
    private val host: String,
    private val port: Int,
    private val deviceId: String,
    private val pins: CastPins,
    private val onMessage: (CastMessage) -> Unit,
    private val onClosed: (reason: String) -> Unit,
    private val pingMs: Long = 5_000,
    private val silenceMs: Long = 15_000,
    private val connectMs: Int = 5_000,
) : CastLink {

    /** Aceita SÓ o certificado de impressão [expected]; sem pino ainda ([expected] null), aceita e anota (primeira vez). */
    internal class PinningTrust(private val expected: String?) : X509TrustManager {
        @Volatile var seen: String? = null
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val leaf = chain?.firstOrNull() ?: throw CertificateException("sem certificado")
            val fp = fingerprint(leaf.encoded)
            seen = fp
            if (expected != null && expected != fp) throw CertificateException("certificado diferente do fixado")
        }
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("não somos servidor")
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private val closed = AtomicBoolean(false)
    private var socket: SSLSocket? = null
    @Volatile private var lastRx = 0L
    private val writeLock = Any()

    /** Conecta e começa a ler. Lança IOException se o aparelho não responde ou o certificado não confere. */
    fun connect() {
        val trust = PinningTrust(pins.get(deviceId))
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        val raw = java.net.Socket()
        raw.connect(InetSocketAddress(host, port), connectMs)
        // Sem nome de servidor: o aparelho não tem nome válido; a identidade é o certificado fixado.
        val s = ctx.socketFactory.createSocket(raw, null, port, true) as SSLSocket
        try {
            s.soTimeout = connectMs
            s.startHandshake()
        } catch (e: IOException) {
            runCatching { s.close() }
            throw e
        }
        if (pins.get(deviceId) == null) trust.seen?.let { pins.put(deviceId, it) }
        s.soTimeout = 1_000   // acorda o leitor para conferir o silêncio
        socket = s
        lastRx = System.nanoTime() / 1_000_000
        thread("cast-read-$deviceId") { readLoop(s) }
        thread("cast-ping-$deviceId") { pingLoop() }
    }

    private fun thread(name: String, body: () -> Unit) = Thread(body, name).apply { isDaemon = true; start() }

    private fun readLoop(s: SSLSocket) {
        try {
            val input = BufferedInputStream(s.getInputStream())
            while (!closed.get()) {
                val m = try { CastWire.readFrame(input) } catch (e: java.net.SocketTimeoutException) {
                    if (nowMs() - lastRx > silenceMs) { finish("sem resposta do aparelho"); return }
                    continue
                } ?: run { finish("aparelho encerrou a conexão"); return }
                lastRx = nowMs()
                onMessage(m)
            }
        } catch (e: Exception) {
            finish(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun pingLoop() {
        while (!closed.get()) {
            try { Thread.sleep(pingMs) } catch (e: InterruptedException) { return }
            if (closed.get()) return
            try { send(CastProtocol.ping()) } catch (e: Exception) { finish("falha ao enviar: ${e.message}"); return }
        }
    }

    override fun send(m: CastMessage) {
        val s = socket ?: throw IOException("não conectado")
        val bytes = CastWire.frame(m)
        synchronized(writeLock) { s.outputStream.write(bytes); s.outputStream.flush() }
    }

    override fun close() { finish("fechado") }

    private fun finish(reason: String) {
        if (!closed.compareAndSet(false, true)) return
        runCatching { socket?.close() }
        onClosed(reason)
    }

    private fun nowMs() = System.nanoTime() / 1_000_000

    companion object {
        fun fingerprint(der: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(der).joinToString(":") { "%02X".format(it) }
    }
}

/**
 * Cola [CastSession] ao [CastLink]: manda o que a sessão pede, repassa o que o aparelho diz e confere os prazos.
 * Tempo entra por parâmetro, então o teste não espera relógio de verdade.
 */
class CastRunner(
    private val session: CastSession,
    private val link: CastLink,
    private val launchTimeoutMs: Long = 15_000,
    private val loadTimeoutMs: Long = 30_000,
) {
    private var startedAt = 0L
    private var loadingSince = 0L

    @Synchronized fun start(nowMs: Long) {
        startedAt = nowMs
        session.start().forEach(link::send)
    }

    @Synchronized fun onMessage(m: CastMessage, nowMs: Long) {
        val before = session.state
        session.onMessage(m).forEach(link::send)
        if (before != CastSession.State.Loading && session.state == CastSession.State.Loading) loadingSince = nowMs
        if (session.state is CastSession.State.Failed || session.state == CastSession.State.Ended || session.state == CastSession.State.Finished) {
            link.close()
        }
    }

    /** Chamar de tempos em tempos (1 s). Dá a sessão por falha se o app não sobe ou a mídia não carrega a tempo. */
    @Synchronized fun tick(nowMs: Long) {
        when (session.state) {
            CastSession.State.Launching -> if (nowMs - startedAt > launchTimeoutMs) fail("app não subiu no aparelho")
            CastSession.State.Loading -> if (nowMs - loadingSince > loadTimeoutMs) fail("mídia não carregou")
            else -> {}
        }
    }

    @Synchronized fun connectionLost(reason: String) {
        if (session.state !is CastSession.State.Failed && session.state != CastSession.State.Ended && session.state != CastSession.State.Finished) {
            session.fail(reason)
        }
    }

    private fun fail(reason: String) { session.fail(reason); link.close() }
}
