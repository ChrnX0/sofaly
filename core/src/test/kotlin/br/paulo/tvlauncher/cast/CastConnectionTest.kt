package br.paulo.tvlauncher.cast

import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Aparelho Cast de mentira: TLS de verdade com certificado autoassinado, falando o protocolo real (inclui deviceauth). */
class CastConnectionTest {
    private val servers = mutableListOf<FakeReceiver>()
    private val conns = mutableListOf<CastConnection>()

    @After fun limpa() { conns.forEach { runCatching { it.close() } }; servers.forEach { it.stop() } }

    private fun tls(cn: String) = CastTestCerts.selfSigned(cn)

    enum class Auth { Good, Silent, BadSignature, WrongNonce, Error }

    /**
     * [tls] = certificado do TLS (gira em aparelho de verdade); [device] = certificado estável que assina a prova.
     * [script] roda depois da prova.
     */
    inner class FakeReceiver(
        private val tlsId: CastTestCerts.Identity, private val device: CastTestCerts.Identity = tlsId,
        private val auth: Auth = Auth.Good, private val script: (SSLSocket, FakeReceiver) -> Unit,
    ) {
        val seen = CopyOnWriteArrayList<CastMessage>()
        private val ss: SSLServerSocket
        val port: Int
        init {
            val ks = tlsId.ks
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, "changeit".toCharArray()) }
            val ctx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
            ss = ctx.serverSocketFactory.createServerSocket(0) as SSLServerSocket
            port = ss.localPort
            Thread {
                try { while (true) { val c = ss.accept() as SSLSocket
                    Thread { try { c.startHandshake(); if (answerAuth(c)) script(c, this) } catch (e: Exception) { } finally { runCatching { c.close() } } }.apply { isDaemon = true }.start() } }
                catch (e: IOException) { }
            }.apply { isDaemon = true }.start()
            servers += this
        }
        private fun answerAuth(c: SSLSocket): Boolean {
            val ch = CastWire.readFrame(c.inputStream) ?: return false
            if (ch.namespace != CastProtocol.NS_DEVICEAUTH) { seen += ch; return false }
            val nonce = CastTestCerts.nonceOf(ch)
            val leaf = tlsId.cert.encoded
            val reply = when (auth) {
                // Mudo de verdade: segura a conexão até o CLIENTE fechar. Nunca fecha por conta própria, então só o prazo do
                // cliente pode fazer o connect falhar (antes dormia 6 s e o teste comparava relógio: falhava em runner lento).
                Auth.Silent -> { runCatching { c.soTimeout = 0; c.inputStream.read() }; return false }
                Auth.Error -> CastTestCerts.authError()
                Auth.Good -> CastTestCerts.authResponse(device, leaf, nonce)
                Auth.WrongNonce -> CastTestCerts.authResponse(device, leaf, nonce, echoNonce = ByteArray(16) { 1 })
                Auth.BadSignature -> CastTestCerts.authResponse(device, leaf, nonce, signWith = tls("outra").key)
            }
            c.outputStream.write(CastWire.frame(reply)); c.outputStream.flush()
            return auth == Auth.Good
        }
        fun stop() { runCatching { ss.close() } }
        fun reply(c: SSLSocket, ns: String, json: String, from: String = "receiver-0") {
            c.outputStream.write(CastWire.frame(CastMessage(from, "sender-0", ns, json))); c.outputStream.flush()
        }
    }

    /** Receptor que age como um Chromecast: abre o app, aceita LOAD e responde PING. */
    private fun chromecast(tlsId: CastTestCerts.Identity, device: CastTestCerts.Identity = tlsId, auth: Auth = Auth.Good) =
        FakeReceiver(tlsId, device, auth) { c, me ->
            val inp = c.inputStream
            while (true) {
                val m = CastWire.readFrame(inp) ?: break
                me.seen += m
                val type = JSONObject(m.payload).optString("type")
                when {
                    type == "PING" -> me.reply(c, CastProtocol.NS_HEARTBEAT, """{"type":"PONG"}""")
                    type == "LAUNCH" -> me.reply(c, CastProtocol.NS_RECEIVER,
                        """{"type":"RECEIVER_STATUS","status":{"applications":[{"appId":"CC1AD845","transportId":"tr-1","sessionId":"s-1"}],"volume":{"level":1,"muted":false}}}""")
                    type == "LOAD" -> me.reply(c, CastProtocol.NS_MEDIA,
                        """{"type":"MEDIA_STATUS","requestId":${JSONObject(m.payload).getInt("requestId")},"status":[{"mediaSessionId":7,"playerState":"PLAYING","currentTime":0}]}""", "tr-1")
                }
            }
        }

    private fun connect(host: Int, id: String, pins: CastPins, onMsg: (CastMessage) -> Unit = {}, onClosed: (String) -> Unit = {},
                        ping: Long = 5_000, silence: Long = 15_000, requireChain: Boolean = false,
                        roots: List<java.security.cert.X509Certificate> = CastRoots.all): CastConnection {
        val c = CastConnection("127.0.0.1", host, id, pins, onMsg, onClosed, ping, silence, 3_000, requireChain, roots)
        conns += c; c.connect(); return c
    }

    @Test fun transmissaoDePontaAPontaComAparelhoDeMentira() {
        val r = chromecast(tls("fake-1"))
        val pins = MemoryCastPins()
        val playing = CountDownLatch(1)
        lateinit var runner: CastRunner
        val conn = connect(r.port, "dev1", pins, onMsg = { m ->
            runner.onMessage(m, System.currentTimeMillis())
            if (runner.toString().isNotEmpty() && (CastProtocol.parse(m) as? CastProtocol.Incoming.Media)?.state == "PLAYING") playing.countDown()
        })
        val session = CastSession(CastSession.Job("http://192.168.1.10:8080/a.mp4", "video/mp4"))
        runner = CastRunner(session, conn)
        runner.start(System.currentTimeMillis())
        assertTrue("não chegou a tocar", playing.await(5, TimeUnit.SECONDS))
        assertTrue(session.state is CastSession.State.Playing)
        assertEquals(listOf("CONNECT", "LAUNCH", "CONNECT", "LOAD"), r.seen.map { JSONObject(it.payload).getString("type") })
        assertEquals("tr-1", r.seen.last().destination)
    }

    @Test fun primeiraConexaoFixaOCertificadoDoAparelho() {
        val id = tls("fake-1")
        val r = chromecast(id); val pins = MemoryCastPins()
        assertNull(pins.get("dev1"))
        connect(r.port, "dev1", pins)
        assertTrue(pins.get("dev1")!!.matches(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")))
        assertEquals(CastDeviceAuth.fingerprint(id.cert.encoded), pins.get("dev1"))
    }

    @Test fun mesmoAparelhoReconectaComOPinoGuardado() {
        val r = chromecast(tls("fake-1")); val pins = MemoryCastPins()
        connect(r.port, "dev1", pins); val fp = pins.get("dev1")
        connect(r.port, "dev1", pins)
        assertEquals(fp, pins.get("dev1"))
    }

    // cast-1: o certificado TLS gira, o do aparelho não
    @Test fun certificadoTlsGiraMasAparelhoContinuaOMesmo() {
        val device = tls("device")
        val antes = chromecast(tls("leaf-dia-1"), device); val pins = MemoryCastPins()
        connect(antes.port, "dev1", pins); val fp = pins.get("dev1")
        val depois = chromecast(tls("leaf-dia-2"), device)     // outro TLS, mesmo aparelho
        connect(depois.port, "dev1", pins)
        assertEquals(fp, pins.get("dev1"))
    }

    @Test fun outroAparelhoNoLugarEhRecusadoSemEnviarNadaEPodeSerTrocadoPeloDono() {
        val certo = chromecast(tls("fake-1")); val pins = MemoryCastPins()
        connect(certo.port, "dev1", pins)
        val impostor = chromecast(tls("fake-1"))   // mesmo nome, outro par de chaves
        val e = assertThrows(CastPinMismatch::class.java) { connect(impostor.port, "dev1", pins) }
        assertEquals("dev1", e.deviceId)
        Thread.sleep(200)
        assertTrue("o impostor não pode ver nenhuma mensagem", impostor.seen.isEmpty())
        pins.remove("dev1")                         // o dono confirmou na tela
        connect(impostor.port, "dev1", pins)
        assertEquals(e.seen, pins.get("dev1"))
    }

    @Test fun provaDeIdentidadeInvalidaDerrubaAntesDeQualquerMensagem() {
        for (modo in listOf(Auth.BadSignature, Auth.WrongNonce, Auth.Error)) {
            val r = chromecast(tls("x"), auth = modo); val pins = MemoryCastPins()
            assertThrows("modo $modo", IOException::class.java) { connect(r.port, "d", pins) }
            assertNull("não fixa quem falhou na prova ($modo)", pins.get("d"))
            assertTrue(r.seen.isEmpty())
        }
    }

    /** O cliente desiste sozinho (prazo de 3 s do connect), com o motivo certo; se ficasse esperando para sempre, o timeout trava o teste. */
    @Test(timeout = 30_000) fun aparelhoQueNaoRespondeAoDesafioDaErro() {
        val r = chromecast(tls("x"), auth = Auth.Silent)
        val e = assertThrows(IOException::class.java) { connect(r.port, "d", MemoryCastPins()) }
        assertTrue("motivo: ${e.message}", e.message.orEmpty().contains("não respondeu ao desafio"))
    }

    @Test fun cadeiaCastObrigatoriaSoPassaComRaizConhecida() {
        val device = tls("device")
        val r = chromecast(tls("leaf"), device)
        assertThrows(IOException::class.java) { connect(r.port, "d", MemoryCastPins(), requireChain = true) }   // raízes reais: não confere
        connect(r.port, "d2", MemoryCastPins(), requireChain = true, roots = listOf(device.cert))              // raiz de teste: confere
    }

    @Test fun pinoDeUmAparelhoNaoValeParaOutro() {
        val a = chromecast(tls("a")); val b = chromecast(tls("b")); val pins = MemoryCastPins()
        connect(a.port, "devA", pins); connect(b.port, "devB", pins)
        assertTrue(pins.get("devA") != pins.get("devB"))
    }

    @Test fun batimentoMantemAConexaoEPingEhRespondido() {
        val r = chromecast(tls("fake-1")); val got = CopyOnWriteArrayList<String>()
        connect(r.port, "dev1", MemoryCastPins(), onMsg = { got += CastProtocol.parse(it).javaClass.simpleName }, ping = 100, silence = 2_000)
        Thread.sleep(700)
        assertTrue("PONGs: $got", got.count { it == "Pong" } >= 3)
        assertTrue(r.seen.count { JSONObject(it.payload).optString("type") == "PING" } >= 3)
    }

    @Test fun aparelhoMudoDerrubaPeloSilencio() {
        val mudo = FakeReceiver(tls("m")) { c, _ -> Thread.sleep(5_000) }
        val closed = CountDownLatch(1); var why = ""
        connect(mudo.port, "dev1", MemoryCastPins(), onClosed = { why = it; closed.countDown() }, ping = 10_000, silence = 1_200)
        assertTrue(closed.await(5, TimeUnit.SECONDS)); assertEquals("sem resposta do aparelho", why)
    }

    // cast-3: quadro que chega em duas levas, com mais de 1 s entre elas, não pode dessincronizar o fluxo
    @Test fun quadroPelaMetadeComPausaLongaChegaInteiro() {
        val r = FakeReceiver(tls("lento")) { c, _ ->
            val bytes = CastWire.frame(CastMessage("receiver-0", "sender-0", CastProtocol.NS_RECEIVER, """{"type":"RECEIVER_STATUS","x":"${"a".repeat(300)}"}"""))
            c.outputStream.write(bytes, 0, 10); c.outputStream.flush()
            Thread.sleep(1_600)                                    // passa do soTimeout de 1 s no meio do quadro
            c.outputStream.write(bytes, 10, bytes.size - 10); c.outputStream.flush()
            c.outputStream.write(CastWire.frame(CastProtocol.pong())); c.outputStream.flush()
            Thread.sleep(3_000)
        }
        val got = CopyOnWriteArrayList<CastMessage>(); val closed = CountDownLatch(1)
        connect(r.port, "dev1", MemoryCastPins(), onMsg = { got += it }, onClosed = { closed.countDown() }, ping = 10_000, silence = 5_000)
        Thread.sleep(2_600)
        assertEquals("recebidos: ${got.map { it.payload.take(30) }}", 2, got.size)
        assertEquals(CastProtocol.NS_RECEIVER, got[0].namespace)
        assertEquals("PONG", JSONObject(got[1].payload).getString("type"))
        assertEquals(1L, closed.count)   // seguiu viva
    }

    @Test fun aparelhoQueFechaAvisa() {
        val f = FakeReceiver(tls("f")) { c, _ -> /* fecha logo */ }
        val closed = CountDownLatch(1); var why = ""
        connect(f.port, "dev1", MemoryCastPins(), onClosed = { why = it; closed.countDown() })
        assertTrue(closed.await(5, TimeUnit.SECONDS)); assertNotNull(why)
    }

    @Test fun portaFechadaDaErroEmVezDeTravar() {
        val livre = ServerSocket(0).use { it.localPort }
        assertThrows(IOException::class.java) { connect(livre, "dev1", MemoryCastPins()) }
    }

    @Test fun fecharDuasVezesAvisaUmaVezSo() {
        val r = chromecast(tls("fake-1")); var n = 0
        val c = connect(r.port, "dev1", MemoryCastPins(), onClosed = { n++ })
        c.close(); c.close(); Thread.sleep(200)
        assertEquals(1, n)
    }

    // cast-6: cancelar durante o handshake não deixa soquete vazando nem conexão meio-viva
    @Test fun fecharDuranteOHandshakeAbortaEDeixaSoqueteFechado() {
        val mudo = ServerSocket(0)     // aceita TCP mas nunca fala TLS
        val aceito = CopyOnWriteArrayList<java.net.Socket>()
        Thread { try { aceito += mudo.accept() } catch (e: IOException) { } }.apply { isDaemon = true }.start()
        val c = CastConnection("127.0.0.1", mudo.localPort, "d", MemoryCastPins(), {}, {}, connectMs = 8_000)
        conns += c
        var erro: Throwable? = null
        val t = Thread { try { c.connect() } catch (e: Throwable) { erro = e } }.apply { start() }
        Thread.sleep(500)
        c.close()
        t.join(3_000)
        assertFalse("connect() ainda preso após close()", t.isAlive)
        assertTrue(erro is IOException)
        assertThrows(IOException::class.java) { c.send(CastProtocol.ping()) }   // nada de escrita em conexão morta
        mudo.close(); aceito.forEach { runCatching { it.close() } }
    }

    @Test fun enviarDepoisDeFecharDaErro() {
        val r = chromecast(tls("fake-1"))
        val c = connect(r.port, "dev1", MemoryCastPins())
        c.close()
        assertThrows(IOException::class.java) { c.send(CastProtocol.ping()) }
    }

    @Test fun conectarDepoisDeFecharDaErro() {
        val r = chromecast(tls("fake-1"))
        val c = CastConnection("127.0.0.1", r.port, "d", MemoryCastPins(), {}, {})
        conns += c; c.close()
        assertThrows(IOException::class.java) { c.connect() }
    }
}

class CastRunnerTest {
    private class Link : CastLink { val sent = mutableListOf<CastMessage>(); var closed = false
        override fun send(m: CastMessage) { sent += m }; override fun close() { closed = true } }
    private val job = CastSession.Job("http://h/a.mp4", "video/mp4")
    private fun rs(app: String) = CastMessage("receiver-0", "sender-0", CastProtocol.NS_RECEIVER,
        """{"type":"RECEIVER_STATUS","status":{"applications":[{"appId":"$app","transportId":"t","sessionId":"s"}]}}""")

    @Test fun appQueNaoSobeDaFalhaEFecha() {
        val l = Link(); val s = CastSession(job); val r = CastRunner(s, l, launchTimeoutMs = 15_000)
        r.start(0); r.tick(14_000); assertFalse(l.closed)
        r.tick(15_001)
        assertEquals(CastSession.State.Failed("app não subiu no aparelho"), s.state); assertTrue(l.closed)
    }

    @Test fun midiaQueNaoCarregaDaFalha() {
        val l = Link(); val s = CastSession(job); val r = CastRunner(s, l, loadTimeoutMs = 30_000)
        r.start(0); r.onMessage(rs("CC1AD845"), 1_000)
        assertEquals(CastSession.State.Loading, s.state)
        r.tick(30_500); assertFalse(l.closed)
        r.tick(31_001); assertTrue(s.state is CastSession.State.Failed); assertTrue(l.closed)
    }

    @Test fun conexaoPerdidaMarcaFalhaMasNaoSobrescreveFim() {
        val l = Link(); val s = CastSession(job); val r = CastRunner(s, l)
        r.start(0); r.connectionLost("queda"); assertEquals(CastSession.State.Failed("queda"), s.state)
        r.connectionLost("outra"); assertEquals(CastSession.State.Failed("queda"), s.state)
    }

    // cast-8 no corredor: cancelar subindo espera o app aparecer, manda STOP e só então fecha
    @Test fun cancelarSubindoMandaStopDepoisFecha() {
        val l = Link(); val s = CastSession(job); val r = CastRunner(s, l)
        r.start(0); r.stop(1_000)
        assertEquals(CastSession.State.Stopping, s.state); assertFalse(l.closed)
        r.onMessage(rs("CC1AD845"), 1_500)
        assertEquals("STOP", org.json.JSONObject(l.sent.last().payload).getString("type"))
        assertEquals(CastSession.State.Ended, s.state); assertTrue(l.closed)
    }

    @Test fun cancelarSubindoSemRespostaDesisteNoPrazo() {
        val l = Link(); val s = CastSession(job); val r = CastRunner(s, l, stopTimeoutMs = 5_000)
        r.start(0); r.stop(1_000); r.tick(5_999); assertFalse(l.closed)
        r.tick(6_001); assertEquals(CastSession.State.Ended, s.state); assertTrue(l.closed)
    }

    private fun semApp() = CastMessage("receiver-0", "sender-0", CastProtocol.NS_RECEIVER, """{"type":"RECEIVER_STATUS","status":{}}""")
    private fun stops(l: Link) = l.sent.count { org.json.JSONObject(it.payload).optString("type") == "STOP" }

    // O STOP sai, mas a conexão só fecha quando o aparelho confirma que o app saiu (fechar na hora perdia a confirmação e a nova tentativa)
    @Test fun cancelarComAppNoArMandaStopEEsperaAConfirmacao() {
        val l = Link(); val s = CastSession(job); val r = CastRunner(s, l)
        r.start(0); r.onMessage(rs("CC1AD845"), 100); r.stop(200)
        assertEquals("STOP", org.json.JSONObject(l.sent.last().payload).getString("type"))
        assertFalse(l.closed); assertTrue(r.closing()); assertEquals(CastSession.State.Ended, s.state)
        r.onMessage(rs("CC1AD845"), 300); assertFalse(l.closed)   // ainda com o app: não é confirmação
        r.onMessage(semApp(), 400); assertTrue(l.closed); assertFalse(r.closing())
    }

    @Test fun semConfirmacaoRepeteOStopUmaVezEFechaNoPrazo() {
        val l = Link(); val s = CastSession(job); val r = CastRunner(s, l, ackWaitMs = 4_000, ackRetryMs = 1_500)
        r.start(0); r.onMessage(rs("CC1AD845"), 100); r.stop(200)
        assertEquals(1, stops(l)); r.tick(1_000); assertEquals(1, stops(l))
        r.tick(1_800); assertEquals(2, stops(l)); r.tick(3_000); assertEquals(2, stops(l)); assertFalse(l.closed)
        r.tick(4_300); assertTrue(l.closed); assertFalse(r.closing())
    }

    @Test fun stopQueNaoSaiFechaNaHoraEGuardaOErro() {
        val l = object : CastLink { var closed = false
            override fun send(m: CastMessage) { if (org.json.JSONObject(m.payload).optString("type") == "STOP") throw IOException("conexão fechada") }
            override fun close() { closed = true } }
        val s = CastSession(job); val r = CastRunner(s, l)
        r.start(0); r.onMessage(rs("CC1AD845"), 100); r.stop(200)
        assertTrue(l.closed); assertEquals("conexão fechada", r.stopError)
    }

    @Test fun midiaQueAcabaManaStopAntesDeFecharOLink() {
        val l = Link(); val s = CastSession(job); val r = CastRunner(s, l)
        r.start(0); r.onMessage(rs("CC1AD845"), 100)
        r.onMessage(CastMessage("t", "sender-0", CastProtocol.NS_MEDIA,
            """{"type":"MEDIA_STATUS","requestId":2,"status":[{"mediaSessionId":7,"playerState":"IDLE","idleReason":"FINISHED"}]}"""), 200)
        assertEquals(CastSession.State.Finished, s.state)
        assertEquals("STOP", org.json.JSONObject(l.sent.last().payload).getString("type")); assertTrue(l.closed)
    }

    @Test fun prazoDeCarregamentoTentaStopAntesDeFechar() {
        val l = Link(); val s = CastSession(job); val r = CastRunner(s, l, loadTimeoutMs = 1_000)
        r.start(0); r.onMessage(rs("CC1AD845"), 100); r.tick(2_000)
        assertEquals("STOP", org.json.JSONObject(l.sent.last().payload).getString("type")); assertTrue(l.closed)
    }
}
