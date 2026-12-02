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

/** Aparelho Cast de mentira: TLS de verdade com certificado autoassinado, falando o protocolo real. */
class CastConnectionTest {
    private val servers = mutableListOf<FakeReceiver>()
    private val conns = mutableListOf<CastConnection>()

    @After fun limpa() { conns.forEach { runCatching { it.close() } }; servers.forEach { it.stop() } }

    private fun keystore(cn: String): KeyStore {
        val dir = Files.createTempDirectory("cast").toFile()
        val f = File(dir, "k.p12")
        val p = ProcessBuilder("keytool", "-genkeypair", "-keystore", f.path, "-storetype", "PKCS12", "-alias", "a",
            "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=$cn", "-storepass", "changeit", "-validity", "2")
            .redirectErrorStream(true).start()
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        assertEquals(out, 0, p.waitFor())
        return KeyStore.getInstance("PKCS12").apply { f.inputStream().use { load(it, "changeit".toCharArray()) } }
    }

    inner class FakeReceiver(ks: KeyStore, private val script: (SSLSocket, FakeReceiver) -> Unit) {
        val seen = CopyOnWriteArrayList<CastMessage>()
        private val ss: SSLServerSocket
        val port: Int
        init {
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, "changeit".toCharArray()) }
            val ctx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
            ss = ctx.serverSocketFactory.createServerSocket(0) as SSLServerSocket
            port = ss.localPort
            Thread {
                try { while (true) { val c = ss.accept() as SSLSocket
                    Thread { try { c.startHandshake(); script(c, this) } catch (e: Exception) { } finally { runCatching { c.close() } } }.apply { isDaemon = true }.start() } }
                catch (e: IOException) { }
            }.apply { isDaemon = true }.start()
            servers += this
        }
        fun stop() { runCatching { ss.close() } }
        fun reply(c: SSLSocket, ns: String, json: String, from: String = "receiver-0") {
            c.outputStream.write(CastWire.frame(CastMessage(from, "sender-0", ns, json))); c.outputStream.flush()
        }
    }

    /** Receptor que age como um Chromecast: abre o app, aceita LOAD e responde PING. */
    private fun chromecast(ks: KeyStore) = FakeReceiver(ks) { c, me ->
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
                    """{"type":"MEDIA_STATUS","status":[{"mediaSessionId":7,"playerState":"PLAYING","currentTime":0}]}""", "tr-1")
            }
        }
    }

    private fun connect(host: Int, id: String, pins: CastPins, onMsg: (CastMessage) -> Unit = {}, onClosed: (String) -> Unit = {},
                        ping: Long = 5_000, silence: Long = 15_000): CastConnection {
        val c = CastConnection("127.0.0.1", host, id, pins, onMsg, onClosed, ping, silence, 3_000)
        conns += c; c.connect(); return c
    }

    @Test fun transmissaoDePontaAPontaComAparelhoDeMentira() {
        val r = chromecast(keystore("fake-1"))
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

    @Test fun primeiraConexaoFixaOCertificado() {
        val r = chromecast(keystore("fake-1")); val pins = MemoryCastPins()
        assertNull(pins.get("dev1"))
        connect(r.port, "dev1", pins)
        assertTrue(pins.get("dev1")!!.matches(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")))
    }

    @Test fun mesmoAparelhoReconectaComOPinoGuardado() {
        val r = chromecast(keystore("fake-1")); val pins = MemoryCastPins()
        connect(r.port, "dev1", pins); val fp = pins.get("dev1")
        connect(r.port, "dev1", pins)
        assertEquals(fp, pins.get("dev1"))
    }

    @Test fun certificadoTrocadoERecusadoESemEnviarNada() {
        val certo = chromecast(keystore("fake-1")); val pins = MemoryCastPins()
        connect(certo.port, "dev1", pins)
        val impostor = chromecast(keystore("fake-1"))   // mesmo nome, outro par de chaves
        assertThrows(IOException::class.java) { connect(impostor.port, "dev1", pins) }
        Thread.sleep(200)
        assertTrue("o impostor não pode ver nenhuma mensagem", impostor.seen.isEmpty())
    }

    @Test fun pinoDeUmAparelhoNaoValeParaOutro() {
        val a = chromecast(keystore("a")); val b = chromecast(keystore("b")); val pins = MemoryCastPins()
        connect(a.port, "devA", pins); connect(b.port, "devB", pins)
        assertTrue(pins.get("devA") != pins.get("devB"))
    }

    @Test fun batimentoMantemAConexaoEPingEhRespondido() {
        val r = chromecast(keystore("fake-1")); val got = CopyOnWriteArrayList<String>()
        connect(r.port, "dev1", MemoryCastPins(), onMsg = { got += CastProtocol.parse(it).javaClass.simpleName }, ping = 100, silence = 2_000)
        Thread.sleep(700)
        assertTrue("PONGs: $got", got.count { it == "Pong" } >= 3)
        assertTrue(r.seen.count { JSONObject(it.payload).optString("type") == "PING" } >= 3)
    }

    @Test fun aparelhoMudoDerrubaPeloSilencio() {
        val mudo = FakeReceiver(keystore("m")) { c, _ -> Thread.sleep(5_000) }
        val closed = CountDownLatch(1); var why = ""
        connect(mudo.port, "dev1", MemoryCastPins(), onClosed = { why = it; closed.countDown() }, ping = 10_000, silence = 1_200)
        assertTrue(closed.await(5, TimeUnit.SECONDS)); assertEquals("sem resposta do aparelho", why)
    }

    @Test fun aparelhoQueFechaAvisa() {
        val f = FakeReceiver(keystore("f")) { c, _ -> /* fecha logo */ }
        val closed = CountDownLatch(1); var why = ""
        connect(f.port, "dev1", MemoryCastPins(), onClosed = { why = it; closed.countDown() })
        assertTrue(closed.await(5, TimeUnit.SECONDS)); assertNotNull(why)
    }

    @Test fun portaFechadaDaErroEmVezDeTravar() {
        val livre = ServerSocket(0).use { it.localPort }
        assertThrows(IOException::class.java) { connect(livre, "dev1", MemoryCastPins()) }
    }

    @Test fun fecharDuasVezesAvisaUmaVezSo() {
        val r = chromecast(keystore("fake-1")); var n = 0
        val c = connect(r.port, "dev1", MemoryCastPins(), onClosed = { n++ })
        c.close(); c.close(); Thread.sleep(200)
        assertEquals(1, n)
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
}
