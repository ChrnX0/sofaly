package br.paulo.tvlauncher.cast

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

class CastSenderTest {
    private val job = CastSession.Job("http://cdn.exemplo.com/f.mp4", "video/mp4", title = "Filme")

    /** Aparelho de mentira: guarda o que recebeu e deixa o teste "responder" como se fosse o Chromecast. */
    private class FakeDial(private val failWith: Exception? = null) : CastSender.Dial {
        val sent = CopyOnWriteArrayList<CastMessage>()
        @Volatile var closed = false
        lateinit var deliver: (CastMessage) -> Unit
        lateinit var dropped: (String) -> Unit
        override fun connect() { failWith?.let { throw it } }
        val sentOn = CopyOnWriteArrayList<String>()
        override fun send(m: CastMessage) { sent += m; sentOn += Thread.currentThread().name }
        override fun close() { if (!closed) { closed = true; dropped("fechado") } }
        fun types() = sent.map { JSONObject(it.payload).getString("type") }
    }

    private fun receiver(json: String) = CastMessage("receiver-0", "sender-0", CastProtocol.NS_RECEIVER, json)
    private val rodando = receiver("""{"type":"RECEIVER_STATUS","status":{"applications":[{"appId":"${CastProtocol.DEFAULT_MEDIA_RECEIVER}","transportId":"tr-1","sessionId":"s-1"}]}}""")
    private fun media(state: String, req: Int = 2) = CastMessage("tr-1", "sender-0", CastProtocol.NS_MEDIA,
        """{"type":"MEDIA_STATUS","requestId":$req,"status":[{"mediaSessionId":7,"playerState":"$state","currentTime":3.0}]}""")

    private fun until(ms: Long = 3_000, c: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!c() && System.currentTimeMillis() < end) Thread.sleep(10)
        assertTrue("tempo esgotado", c())
    }

    private fun make(d: FakeDial, states: MutableList<CastSession.State>): CastSender =
        CastSender(job, { onMsg, onClosed -> d.deliver = onMsg; d.dropped = onClosed; d }, { states += it }, tickMs = 10)

    @Test fun caminhoFelizAteOFim() {
        val d = FakeDial(); val st = CopyOnWriteArrayList<CastSession.State>()
        val s = make(d, st); s.start()
        until { d.types().contains("LAUNCH") }
        d.deliver(rodando)
        until { d.types().contains("LOAD") }
        d.deliver(media("PLAYING"))
        until { s.state is CastSession.State.Playing }
        d.deliver(media("IDLE").let { CastMessage(it.source, it.destination, it.namespace, it.payload.replace("\"IDLE\"", "\"IDLE\",\"idleReason\":\"FINISHED\"")) })
        until { s.state == CastSession.State.Finished }
        until { d.closed }
        assertTrue(st.any { it == CastSession.State.Launching }); assertTrue(st.last() == CastSession.State.Finished)
        assertEquals("sem repetir estado seguido", st.size, st.zipWithNext().count { (a, b) -> a != b } + 1)
    }

    @Test fun pararMandaStopDoAppEFecha() {
        val d = FakeDial(); val st = CopyOnWriteArrayList<CastSession.State>()
        val s = make(d, st); s.start()
        until { d.types().contains("LAUNCH") }
        d.deliver(rodando); d.deliver(media("PLAYING"))
        until { s.state is CastSession.State.Playing }
        s.stop()
        until { d.types().contains("STOP") }
        assertFalse("espera o aparelho confirmar antes de fechar", d.closed)
        d.deliver(CastMessage("receiver-0", "sender-0", CastProtocol.NS_RECEIVER, """{"type":"RECEIVER_STATUS","status":{}}"""))
        until { d.closed }
        assertEquals(CastSession.State.Ended, s.state)
    }

    @Test fun pararEscreveForaDaThreadDeQuemChama() {
        val d = FakeDial(); val st = CopyOnWriteArrayList<CastSession.State>()
        val s = make(d, st); s.start()
        until { d.types().contains("LAUNCH") }
        d.deliver(rodando); d.deliver(media("PLAYING"))
        until { s.state is CastSession.State.Playing }
        val chamador = Thread.currentThread().name
        s.stop()
        until { d.types().contains("STOP") }
        val tipos = d.types()
        val onde = tipos.indices.filter { tipos[it] == "STOP" }.map { d.sentOn[it] }
        assertTrue("o STOP não pode sair na thread de quem chamou (a principal, no app): $onde", onde.isNotEmpty() && onde.none { it == chamador })
    }

    @Test fun pausaEContinuaSoComMidia() {
        val d = FakeDial(); val st = CopyOnWriteArrayList<CastSession.State>()
        val s = make(d, st); s.start()
        until { d.types().contains("LAUNCH") }
        s.pause(); assertFalse(d.types().contains("PAUSE"))
        d.deliver(rodando); d.deliver(media("PLAYING"))
        until { s.state is CastSession.State.Playing }
        s.pause(); s.play()
        until { d.types().count { it == "PAUSE" || it == "PLAY" } == 2 }
        assertEquals(listOf("PAUSE", "PLAY"), d.types().filter { it == "PAUSE" || it == "PLAY" })
        s.stop()
    }

    @Test fun pinTrocadoNaoEnviaENaoFechaSemAviso() {
        val d = FakeDial(CastPinMismatch("id", "aa")); val st = CopyOnWriteArrayList<CastSession.State>()
        val s = make(d, st); s.start()
        until { s.state is CastSession.State.Failed }
        assertTrue(s.identityChanged); assertTrue(d.sent.isEmpty())
    }

    @Test fun semRedeViraFalha() {
        val d = FakeDial(IOException("sem rota")); val st = CopyOnWriteArrayList<CastSession.State>()
        val s = make(d, st); s.start()
        until { s.state is CastSession.State.Failed }
        assertFalse(s.identityChanged); assertEquals(CastSession.State.Failed("sem rota"), s.state)
    }

    @Test fun conexaoCaiDepoisDeTocarViraFalha() {
        val d = FakeDial(); val st = CopyOnWriteArrayList<CastSession.State>()
        val s = make(d, st); s.start()
        until { d.types().contains("LAUNCH") }
        d.deliver(rodando); d.deliver(media("PLAYING"))
        until { s.state is CastSession.State.Playing }
        d.dropped("silêncio")
        until { s.state is CastSession.State.Failed }
    }

    @Test fun pararAntesDeConectarNaoTravaNemEnvia() {
        val d = FakeDial(); val st = CopyOnWriteArrayList<CastSession.State>()
        val s = make(d, st)
        s.stop(); s.start()
        Thread.sleep(150)
        assertTrue(d.closed); assertFalse(d.types().contains("LAUNCH"))
    }
}
