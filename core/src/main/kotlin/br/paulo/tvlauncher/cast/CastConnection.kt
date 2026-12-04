package br.paulo.tvlauncher.cast

import br.paulo.tvlauncher.ClockAge
import java.io.BufferedInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * Conexão TLS (porta 8009) com UM aparelho Cast: identidade, quadros, batimento e fim de conexão.
 * Porquê: o aparelho usa certificado TLS AUTOASSINADO e de vida curta (gira em dias); a verificação normal recusa, o
 * projeto proíbe desligá-la, e fixar esse certificado quebrava quando ele girava (cast-1, 02/12/2026).
 * Para quê: conversar com Chromecast sem enfraquecer a segurança e sem perder o aparelho quando o certificado gira.
 * Como: o TLS só entrega o canal e anota o certificado que viu. ANTES de qualquer outra mensagem rodamos o desafio
 * deviceauth ([CastDeviceAuth]): o aparelho prova, assinando nonce + esse certificado TLS, que tem a chave do SEU
 * certificado estável. É esse certificado estável que se fixa por aparelho ([CastPins], na primeira conexão, que o
 * dono pediu escolhendo o aparelho pelo nome). Outro aparelho se passando por ele, ou intermediário no meio, falha na
 * assinatura ou no pino e a conexão cai sem uma única mensagem de controle. Pino diferente = [CastPinMismatch]: só o
 * dono, na tela, troca ([CastPins.remove]); nunca em silêncio.
 * Batimento: o aparelho derruba quem fica "mais que poucos segundos" sem PING/PONG (PROTOCOL.md do gcast; sem número
 * oficial), então mandamos PING a cada [pingMs] e damos a conexão por morta se nada chega em [silenceMs].
 * Liga com: [CastWire] (quadros), [CastDeviceAuth] (identidade), [CastSession] (via [CastRunner]).
 */
interface CastPins {
    fun get(deviceId: String): String?
    fun put(deviceId: String, fingerprint: String)
    /** O dono pediu para esquecer este aparelho (certificado trocado de verdade, aparelho de fábrica). */
    fun remove(deviceId: String)
}

class MemoryCastPins : CastPins {
    private val m = java.util.concurrent.ConcurrentHashMap<String, String>()
    override fun get(deviceId: String) = m[deviceId]
    override fun put(deviceId: String, fingerprint: String) { m[deviceId] = fingerprint }
    override fun remove(deviceId: String) { m.remove(deviceId) }
}

/** O aparelho provou ser OUTRO certificado que o fixado. A tela pergunta ao dono se quer confiar no novo. */
class CastPinMismatch(val deviceId: String, val seen: String) : IOException("aparelho com identidade diferente da fixada")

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
    /** Exigir que a cadeia do aparelho chegue a uma raiz Cast. Desligado até testar com Chromecast real (Sala). */
    private val requireCastChain: Boolean = false,
    private val roots: List<java.security.cert.X509Certificate> = CastRoots.all,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Diagnóstico opcional (sonda de teste na Sala); o app não liga. Só recebe impressões e flags, nunca segredo. */
    private val log: (String) -> Unit = {},
) : CastLink {

    /**
     * Só ANOTA o certificado TLS (autoassinado). Aceitá-lo aqui é seguro porque nada é enviado antes de [CastDeviceAuth]
     * provar, com assinatura sobre este mesmo certificado, quem está do outro lado.
     */
    internal class RecordingTrust : X509TrustManager {
        @Volatile var leafDer: ByteArray? = null
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            leafDer = (chain?.firstOrNull() ?: throw CertificateException("sem certificado")).encoded
        }
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("não somos servidor")
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private val closed = AtomicBoolean(false)
    private val lock = Any()
    @Volatile private var raw: java.net.Socket? = null
    @Volatile private var socket: SSLSocket? = null
    @Volatile private var lastRx = 0L
    private val writeLock = Any()

    /** Conecta, prova a identidade e começa a ler. Lança IOException se não responde, a prova falha ou o pino não confere. */
    fun connect() {
        val trust = RecordingTrust()
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        val r = java.net.Socket()
        synchronized(lock) { if (closed.get()) throw IOException("fechado"); raw = r }   // close() consegue abortar o handshake (cast-6)
        val s: SSLSocket
        val reader: CastWire.FrameReader
        try {
            r.connect(InetSocketAddress(host, port), connectMs)
            // Sem nome de servidor: o aparelho não tem nome válido; a identidade vem do deviceauth.
            s = ctx.socketFactory.createSocket(r, null, port, true) as SSLSocket
            s.soTimeout = connectMs
            s.startHandshake()
            reader = CastWire.FrameReader(BufferedInputStream(s.inputStream))
            authenticate(s, reader, trust.leafDer ?: throw IOException("sem certificado TLS"))
        } catch (e: Exception) {
            runCatching { r.close() }
            throw if (e is IOException) e else IOException(e.message ?: e.javaClass.simpleName, e)
        }
        synchronized(lock) {
            if (closed.get()) { runCatching { s.close() }; throw IOException("fechado") }
            socket = s
        }
        s.soTimeout = 1_000   // acorda o leitor para conferir o silêncio
        lastRx = nowMs()
        thread("cast-read-$deviceId") { readLoop(reader) }
        thread("cast-ping-$deviceId") { pingLoop() }
    }

    private fun authenticate(s: SSLSocket, reader: CastWire.FrameReader, leafDer: ByteArray) {
        val nonce = ByteArray(CastDeviceAuth.NONCE_BYTES).also { java.security.SecureRandom().nextBytes(it) }
        s.outputStream.apply { write(CastWire.frame(CastDeviceAuth.challenge(nonce))); flush() }
        val deadline = nowMs() + connectMs
        var reply: CastMessage? = null
        while (reply == null) {
            val m = try { reader.read() } catch (e: java.net.SocketTimeoutException) { null }
            if (m == null && nowMs() > deadline) throw IOException("aparelho não respondeu ao desafio de identidade")
            if (m != null && m.namespace == CastProtocol.NS_DEVICEAUTH) reply = m   // o resto, antes da prova, é descartado
        }
        val result = try { CastDeviceAuth.verify(reply, nonce, leafDer, clock(), roots) }
        catch (e: CastDeviceAuth.AuthException) { throw IOException("identidade do aparelho: ${e.message}") }
        log("deviceauth ok: certificado do aparelho ${result.fingerprint.take(23)}…, cadeia Cast reconhecida=${result.certified}")
        if (requireCastChain && !result.certified) throw IOException("aparelho sem certificado Cast reconhecido")
        val pinned = pins.get(deviceId)
        if (pinned == null) pins.put(deviceId, result.fingerprint)
        else if (pinned != result.fingerprint) throw CastPinMismatch(deviceId, result.fingerprint)
    }

    private fun thread(name: String, body: () -> Unit) = Thread(body, name).apply { isDaemon = true; start() }

    private fun readLoop(reader: CastWire.FrameReader) {
        try {
            var seen = reader.bytesRead
            while (!closed.get()) {
                val m = try { reader.read() } catch (e: java.net.SocketTimeoutException) {
                    // quadro pela metade: nada se perde ([FrameReader] guarda); só conta como vivo se chegaram bytes novos
                    if (reader.bytesRead != seen) { seen = reader.bytesRead; lastRx = nowMs() }
                    if (nowMs() - lastRx > silenceMs) { finish("sem resposta do aparelho"); return }
                    continue
                } ?: run { finish("aparelho encerrou a conexão"); return }
                seen = reader.bytesRead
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
        if (closed.get()) throw IOException("conexão fechada")
        val s = socket ?: throw IOException("não conectado")
        val bytes = CastWire.frame(m)
        synchronized(writeLock) { s.outputStream.write(bytes); s.outputStream.flush() }
    }

    override fun close() { finish("fechado") }

    private fun finish(reason: String) {
        if (!closed.compareAndSet(false, true)) return
        synchronized(lock) { runCatching { socket?.close() }; runCatching { raw?.close() } }
        onClosed(reason)
    }

    private fun nowMs() = System.nanoTime() / 1_000_000

    companion object {
        fun fingerprint(der: ByteArray): String = CastDeviceAuth.fingerprint(der)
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
    private val stopTimeoutMs: Long = 5_000,
    /** Depois de mandar o STOP, quanto esperar o aparelho confirmar (RECEIVER_STATUS sem o app) antes de fechar a conexão. */
    private val ackWaitMs: Long = 4_000,
    /** Se o aparelho não confirmou até aqui, o STOP sai de novo (uma vez). */
    private val ackRetryMs: Long = 1_500,
) {
    private var ackDeadline = 0L
    private var ackRetryAt = 0L
    private var stopMsg: CastMessage? = null
    private var linkClosed = false
    /** Último erro ao mandar o STOP (conexão já morta, por exemplo); diz por que o aparelho não parou. */
    @Volatile var stopError: String? = null
        private set

    /** STOP mandado e conexão ainda aberta esperando a confirmação: quem chama [tick] não pode parar de chamar. */
    @Synchronized fun closing(): Boolean = ackDeadline != 0L && !linkClosed

    private fun closeLink() { if (!linkClosed) { linkClosed = true; link.close() } }

    private var startedAt = 0L
    private var loadingSince = 0L
    private var stoppingSince = 0L

    @Synchronized fun start(nowMs: Long) {
        startedAt = nowMs
        session.start().forEach(link::send)
    }

    /** Cancelar. Em Launching espera (até [stopTimeoutMs]) o aparelho dizer qual app subiu, para mandar STOP (cast-8). */
    @Synchronized fun stop(nowMs: Long) {
        val out = session.stopCasting()
        out.forEach { m -> runCatching { link.send(m) }.onFailure { stopError = it.message ?: it.javaClass.simpleName } }
        when {
            session.state == CastSession.State.Stopping -> stoppingSince = nowMs
            // STOP saiu: fechar a conexão na hora joga fora a confirmação e não deixa tentar de novo; espera o aparelho dizer que o app saiu.
            out.isNotEmpty() && stopError == null -> { stopMsg = out.last(); ackRetryAt = nowMs + ackRetryMs; ackDeadline = nowMs + ackWaitMs }
            else -> closeLink()
        }
    }

    @Synchronized fun onMessage(m: CastMessage, nowMs: Long) {
        if (ackDeadline != 0L) {   // já pedimos para parar: só falta a confirmação (ou o fim da conexão)
            val inc = CastProtocol.parse(m)
            val appGone = inc is CastProtocol.Incoming.Receiver && inc.appId != CastProtocol.DEFAULT_MEDIA_RECEIVER
            if (appGone || inc is CastProtocol.Incoming.Closed) closeLink()
            return
        }
        val before = session.state
        session.onMessage(m).forEach(link::send)
        if (before != CastSession.State.Loading && session.state == CastSession.State.Loading) loadingSince = nowMs
        if (session.state is CastSession.State.Failed || session.state == CastSession.State.Ended || session.state == CastSession.State.Finished) {
            closeLink()
        }
    }

    /** Chamar de tempos em tempos (1 s). Dá a sessão por falha se o app não sobe ou a mídia não carrega a tempo. */
    @Synchronized fun tick(nowMs: Long) {
        if (ackDeadline != 0L) {
            if (nowMs >= ackDeadline) closeLink()
            else if (ackRetryAt != 0L && nowMs >= ackRetryAt) {
                ackRetryAt = 0
                stopMsg?.let { m -> runCatching { link.send(m) }.onFailure { stopError = it.message ?: it.javaClass.simpleName } }
            }
            return
        }
        when (session.state) {
            CastSession.State.Launching -> if (ClockAge.of(startedAt, nowMs) > launchTimeoutMs) fail("app não subiu no aparelho")
            CastSession.State.Loading -> if (ClockAge.of(loadingSince, nowMs) > loadTimeoutMs) fail("mídia não carregou")
            CastSession.State.Stopping -> if (ClockAge.of(stoppingSince, nowMs) > stopTimeoutMs) { session.abandonStop(); closeLink() }
            else -> {}
        }
    }

    @Synchronized fun connectionLost(reason: String) {
        if (session.state !is CastSession.State.Failed && session.state != CastSession.State.Ended && session.state != CastSession.State.Finished) {
            session.fail(reason)
        }
    }

    private fun fail(reason: String) { session.fail(reason); session.cleanupStop().forEach { runCatching { link.send(it) } }; closeLink() }
}
