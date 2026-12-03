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
    /** Status da NOSSA mídia: vem do transportId do app e é a resposta ao LOAD (requestId 2: LAUNCH=1, LOAD=2). */
    private fun media(state: String, extra: String = "", id: Long = 7, req: Int = 2, source: String = "tr-1") =
        CastMessage(source, "sender-0", CastProtocol.NS_MEDIA,
            """{"type":"MEDIA_STATUS","requestId":$req,"status":[{"mediaSessionId":$id,"playerState":"$state"$extra}]}""")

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

    @Test fun receptorQueFechaAntesDeTocarEFalha() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando())
        s.onMessage(from(CastProtocol.NS_CONNECTION, """{"type":"CLOSE"}"""))
        assertEquals(CastSession.State.Failed("CLOSED"), s.state)
    }

    @Test fun receptorQueFechaDepoisDeTocarEFim() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando()); s.onMessage(media("PLAYING"))
        s.onMessage(from(CastProtocol.NS_CONNECTION, """{"type":"CLOSE"}"""))
        assertEquals(CastSession.State.Ended, s.state)
    }

    @Test fun pararDeTransmitirEncerraOAppEDepoisNadaMais() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando()); s.onMessage(media("PLAYING"))
        val out = s.stopCasting()
        // Primeiro a mídia (namespace media), depois o app (namespace receiver).
        assertEquals(2, out.size)
        assertEquals("STOP", type(out[0])); assertEquals(CastProtocol.NS_MEDIA, out[0].namespace)
        assertEquals("STOP", type(out[1])); assertEquals("s-1", JSONObject(out[1].payload).getString("sessionId"))
        assertTrue(s.onMessage(media("PLAYING")).isEmpty())
        assertEquals(CastSession.State.Ended, s.state)
    }

    @Test fun pararAntesDaMidiaCarregarManda_soOStopDoApp() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando())
        val out = s.stopCasting()
        assertEquals(1, out.size); assertEquals(CastProtocol.NS_RECEIVER, out.single().namespace)
    }

    @Test fun volumeEmGrausLimitados() {
        val s = CastSession(job); s.start()
        assertEquals(1.0, JSONObject(s.setVolume(3.0, null).single().payload).getJSONObject("volume").getDouble("level"), 0.0)
    }

    @Test fun parseDoStatusDoReceptor() {
        val r = CastProtocol.parse(receiverRodando()) as CastProtocol.Incoming.Receiver
        assertEquals("tr-1", r.transportId); assertEquals(0.4, r.volume!!, 0.0); assertEquals(false, r.muted)
    }

    // ---- cast-4: só erro do LAUNCH/LOAD derruba ----
    @Test fun erroDeControleNaoDerrubaATransmissao() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando()); s.onMessage(media("PLAYING"))
        s.seekTo(10.0)   // requestId 3
        s.onMessage(from(CastProtocol.NS_MEDIA, """{"type":"INVALID_REQUEST","requestId":3,"reason":"INVALID_COMMAND"}"""))
        assertEquals(CastSession.State.Playing(false, false, null, null), s.state)
        assertEquals("INVALID_REQUEST", s.controlError)
        // erro de outro remetente (id que não é nosso) também não derruba
        s.onMessage(from(CastProtocol.NS_MEDIA, """{"type":"INVALID_PLAYER_STATE","requestId":999}"""))
        assertTrue(s.state is CastSession.State.Playing)
    }

    @Test fun erroDoLoadOuDoLaunchDerruba() {
        val a = CastSession(job); a.start(); a.onMessage(receiverRodando())
        a.onMessage(from(CastProtocol.NS_MEDIA, """{"type":"LOAD_FAILED","requestId":2}"""))
        assertEquals(CastSession.State.Failed("LOAD_FAILED"), a.state)
        val b = CastSession(job); b.start()
        b.onMessage(from(CastProtocol.NS_RECEIVER, """{"type":"LAUNCH_ERROR","requestId":1,"reason":"NOT_FOUND"}"""))
        assertEquals(CastSession.State.Failed("LAUNCH_ERROR"), b.state)
        // sem requestId enquanto ainda carrega: tratado como erro do carregamento
        val c = CastSession(job); c.start(); c.onMessage(receiverRodando())
        c.onMessage(from(CastProtocol.NS_MEDIA, """{"type":"LOAD_FAILED"}"""))
        assertEquals(CastSession.State.Failed("LOAD_FAILED"), c.state)
    }

    @Test fun erroSemIdComVideoTocandoNaoDerruba() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando()); s.onMessage(media("PLAYING"))
        s.onMessage(from(CastProtocol.NS_MEDIA, """{"type":"INVALID_REQUEST"}"""))
        assertTrue(s.state is CastSession.State.Playing)
    }

    // ---- cast-5: só a NOSSA mídia ----
    @Test fun statusDaMidiaAntigaNaoMexeNaNossaSessao() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando())
        // o aparelho já tocava outra coisa: difusão (requestId 0) com outro mediaSessionId, e depois INTERRUPTED dela
        s.onMessage(media("PLAYING", ",\"currentTime\":50", id = 3, req = 0))
        assertEquals(CastSession.State.Loading, s.state)
        s.onMessage(media("IDLE", ",\"idleReason\":\"INTERRUPTED\"", id = 3, req = 0))
        assertEquals(CastSession.State.Loading, s.state)
        // a resposta ao nosso LOAD liga a sessão
        s.onMessage(media("PLAYING", "", id = 8, req = 2))
        assertTrue(s.state is CastSession.State.Playing)
        // depois, status de outra sessão é ignorado; os controles apontam para a nossa
        s.onMessage(media("IDLE", ",\"idleReason\":\"FINISHED\"", id = 3, req = 0))
        assertTrue(s.state is CastSession.State.Playing)
        assertEquals(8L, JSONObject(s.pause().single().payload).getLong("mediaSessionId"))
    }

    @Test fun statusDeOutraOrigemEIgnorado() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando())
        s.onMessage(media("PLAYING", source = "outro-app"))
        assertEquals(CastSession.State.Loading, s.state)
    }

    @Test fun ligaPelaUrlQuandoOReceptorNaoEchoaORequestId() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando())
        s.onMessage(media("PLAYING", ",\"media\":{\"contentId\":\"http://192.168.1.10:8080/f.mp4\"}", id = 9, req = 0))
        assertTrue(s.state is CastSession.State.Playing)
        assertEquals(9L, JSONObject(s.pause().single().payload).getLong("mediaSessionId"))
    }

    // ---- cast-8: cancelar subindo ----
    @Test fun cancelarSubindoMandaStopQuandoOAppAparece() {
        val s = CastSession(job); s.start()
        assertTrue(s.stopCasting().isEmpty())
        assertEquals(CastSession.State.Stopping, s.state)
        assertTrue(s.onMessage(receiverRodando("YouTube")).isEmpty())          // outro app: ainda espera
        assertEquals(CastSession.State.Stopping, s.state)
        val out = s.onMessage(receiverRodando())
        assertEquals("STOP", type(out.single())); assertEquals("s-1", JSONObject(out.single().payload).getString("sessionId"))
        assertEquals(CastSession.State.Ended, s.state)
    }

    @Test fun cancelarSubindoNaoCarregaAMidia() {
        val s = CastSession(job); s.start(); s.stopCasting()
        assertTrue(s.onMessage(receiverRodando()).none { type(it) == "LOAD" })
    }

    @Test fun prazoDoStopPendenteEncerra() {
        val s = CastSession(job); s.start(); s.stopCasting(); s.abandonStop()
        assertEquals(CastSession.State.Ended, s.state)
    }

    // Chromecast da Sala (03/12/2026): ao acabar sozinho, a conexão fechava sem STOP e o receptor ficava aberto
    @Test fun terminarSozinhoMandaStopDoApp() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando()); s.onMessage(media("PLAYING"))
        val out = s.onMessage(media("IDLE", ",\"idleReason\":\"FINISHED\""))
        assertEquals(CastSession.State.Finished, s.state)
        assertEquals("STOP", type(out.single())); assertEquals("s-1", JSONObject(out.single().payload).getString("sessionId"))
        assertTrue(s.cleanupStop().isEmpty())       // só uma vez
    }

    @Test fun erroDoCarregamentoTambemMandaStop() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando())
        val out = s.onMessage(from(CastProtocol.NS_MEDIA, """{"type":"LOAD_FAILED","requestId":2}"""))
        assertEquals(listOf("STOP"), out.map(::type))
    }

    @Test fun outroAppQueTomouOAparelhoNaoLevaStop() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando()); s.onMessage(media("PLAYING"))
        assertTrue(s.onMessage(receiverRodando("YouTube")).isEmpty())
        assertEquals(CastSession.State.Ended, s.state)
        assertTrue(s.cleanupStop().isEmpty())
    }

    @Test fun falhaPorPrazoAindaTentaOStop() {
        val s = CastSession(job); s.start(); s.onMessage(receiverRodando()); s.fail("mídia não carregou")
        assertEquals(listOf("STOP"), s.cleanupStop().map(::type))
        val sem = CastSession(job); sem.start(); sem.fail("app não subiu")
        assertTrue(sem.cleanupStop().isEmpty())     // nada subiu, nada a parar
    }

    @Test fun estadosTemNomeLegivel() = assertEquals("Launching", CastSession(job).also { it.start() }.state.toString())
}
