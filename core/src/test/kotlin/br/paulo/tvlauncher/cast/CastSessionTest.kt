package br.paulo.tvlauncher.cast

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CastSessionTest {
    private val job = CastSession.Job("http://192.168.1.10:8080/f.mp4", "video/mp4", title = "Filme")
    private fun from(ns: String, json: String) = CastMessage("receiver-0", "sender-0", ns, json)
    private fun type(m: CastMessage) = JSONObject(m.payload).getString("type")

    private fun receiverRodando(app: String = CastProtocol.DEFAULT_MEDIA_RECEIVER) = from(CastProtocol.NS_RECEIVER,
        """{"type":"RECEIVER_STATUS","status":{"applications":[{"appId":"$app","transportId":"tr-1","sessionId":"s-1"}],"volume":{"level":0.4,"muted":false}}}""")
    private fun media(state: String, extra: String = "") = from(CastProtocol.NS_MEDIA,
        """{"type":"MEDIA_STATUS","status":[{"mediaSessionId":7,"playerState":"$state"$extra}]}""")

    @Test fun inicioConectaELancaOReceptorPadrao() {
        val s = CastSession(job)
        val out = s.start()
        assertEquals(listOf("CONNECT", "LAUNCH"), out.map(::type))
        assertEquals(CastProtocol.DEFAULT_MEDIA_RECEIVER, JSONObject(out[1].payload).getString("appId"))
        assertEquals(CastSession.State.Launching, s.state)
    }

    @Test fun soMandaLoadQuandoOAppSobe() {
        val s = CastSession(job); s.start()
        // Status sem app (ainda subindo): nada a enviar.
        assertTrue(s.onMessage(from(CastProtocol.NS_RECEIVER, """{"type":"RECEIVER_STATUS","status":{"volume":{"level":1}}}""")).isEmpty())
        assertEquals(CastSession.State.Launching, s.state)
        val out = s.onMessage(receiverRodando())
        assertEquals(listOf("CONNECT", "LOAD"), out.map(::type))
        assertEquals("tr-1", out[1].destination)
        val media = JSONObject(out[1].payload).getJSONObject("media")
        assertEquals("http://192.168.1.10:8080/f.mp4", media.getString("contentId"))
        assertEquals("BUFFERED", media.getString("streamType"))
        assertEquals("Filme", media.getJSONObject("metadata").getString("title"))
        assertEquals(CastSession.State.Loading, s.state)
    }

    @Test fun appDiferenteNaoRecebeLoad() {
        val s = CastSession(job); s.start()
        assertTrue(s.onMessage(receiverRodando("YouTube")).isEmpty())
        assertEquals(CastSession.State.Launching, s.state)
    }

    @Test fun controlesSoComMidiaCarregada() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando())
        assertTrue(s.pause().isEmpty())       // ainda carregando
        s.onMessage(media("PLAYING", ",\"currentTime\":12.5"))
        assertEquals(CastSession.State.Playing(false, false, 12.5, null), s.state)
        val p = s.pause()
        assertEquals("PAUSE", type(p.single())); assertEquals("tr-1", p.single().destination)
        assertEquals(7L, JSONObject(p.single().payload).getLong("mediaSessionId"))
        assertEquals(90.0, JSONObject(s.seekTo(90.0).single().payload).getDouble("currentTime"), 0.0)
        assertEquals(0.0, JSONObject(s.seekTo(-5.0).single().payload).getDouble("currentTime"), 0.0)
    }

    @Test fun terminouEErro() {
        val a = CastSession(job); a.start(); a.onMessage(receiverRodando()); a.onMessage(media("PLAYING"))
        a.onMessage(media("IDLE", ",\"idleReason\":\"FINISHED\"")); assertEquals(CastSession.State.Finished, a.state)
        val b = CastSession(job); b.start(); b.onMessage(receiverRodando())
        b.onMessage(from(CastProtocol.NS_MEDIA, """{"type":"LOAD_FAILED","requestId":2}"""))
        assertEquals(CastSession.State.Failed("LOAD_FAILED"), b.state)
    }

    @Test fun idleSemMotivoNaoMataOCarregamento() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando()); s.onMessage(media("IDLE"))
        assertEquals(CastSession.State.Loading, s.state)
    }

    @Test fun pingRespondeComPongEOutroAppEncerra() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando()); s.onMessage(media("PLAYING"))
        assertEquals("PONG", type(s.onMessage(from(CastProtocol.NS_HEARTBEAT, """{"type":"PING"}""")).single()))
        s.onMessage(receiverRodando("YouTube"))
        assertEquals(CastSession.State.Ended, s.state)
    }

    @Test fun pararDeTransmitirEncerraOAppEDepoisNadaMais() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando()); s.onMessage(media("PLAYING"))
        val out = s.stopCasting()
        assertEquals("STOP", type(out.single())); assertEquals("s-1", JSONObject(out.single().payload).getString("sessionId"))
        assertTrue(s.onMessage(media("PLAYING")).isEmpty())
        assertEquals(CastSession.State.Ended, s.state)
    }

    @Test fun volumeEmGrausLimitados() {
        val s = CastSession(job); s.start()
        assertEquals(1.0, JSONObject(s.setVolume(3.0, null).single().payload).getJSONObject("volume").getDouble("level"), 0.0)
    }

    @Test fun parseDoStatusDoReceptor() {
        val r = CastProtocol.parse(receiverRodando()) as CastProtocol.Incoming.Receiver
        assertEquals("tr-1", r.transportId); assertEquals(0.4, r.volume!!, 0.0); assertEquals(false, r.muted)
    }
}
