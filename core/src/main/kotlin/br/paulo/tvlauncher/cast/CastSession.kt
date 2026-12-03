package br.paulo.tvlauncher.cast

/**
 * Máquina de estados de UMA transmissão (um vídeo/foto/rádio para um aparelho), sem rede e sem tela.
 * Porquê: a ordem do protocolo (conectar, abrir o receptor, esperar o app subir, só então mandar LOAD) é onde
 * mais se erra; fora do socket ela vira teste de JVM.
 * Para quê: quem tem a conexão (parte de rede, depois) só repassa as mensagens e envia o que sair daqui.
 * Como: [start] devolve o que enviar; cada mensagem recebida entra em [onMessage] e devolve o que enviar.
 * Prazos (app que não sobe, aparelho mudo) são de quem chama: se passar de ~15 s em [State.Launching], chamar [fail].
 * Liga com: [CastProtocol], [CastCompat] (decide antes se vale começar).
 */
class CastSession(private val job: Job) {
    data class Job(
        val url: String, val contentType: String, val live: Boolean = false,
        val title: String? = null, val imageUrl: String? = null, val startSeconds: Double? = null,
    )

    sealed class State {
        object Idle : State()
        object Launching : State()
        object Loading : State()
        data class Playing(val paused: Boolean, val buffering: Boolean, val position: Double?, val duration: Double?) : State()
        object Finished : State()
        data class Failed(val reason: String) : State()
        object Ended : State()
    }

    var state: State = State.Idle
        private set
    private var requestId = 0
    private var transport: String? = null
    private var appSession: String? = null
    private var mediaSession: Long? = null

    private fun nextId() = ++requestId

    fun start(): List<CastMessage> {
        check(state == State.Idle) { "sessão já iniciada" }
        state = State.Launching
        return listOf(CastProtocol.connect(CastProtocol.PLATFORM), CastProtocol.launch(nextId()))
    }

    fun onMessage(m: CastMessage): List<CastMessage> {
        if (state is State.Failed || state == State.Ended || state == State.Finished) return emptyList()
        return when (val inc = CastProtocol.parse(m)) {
            is CastProtocol.Incoming.Ping -> listOf(CastProtocol.pong())
            is CastProtocol.Incoming.Closed -> { state = State.Ended; emptyList() }
            is CastProtocol.Incoming.Receiver -> onReceiver(inc)
            is CastProtocol.Incoming.Media -> { onMedia(inc); emptyList() }
            is CastProtocol.Incoming.Failure -> { state = State.Failed(inc.kind); emptyList() }
            else -> emptyList()
        }
    }

    private fun onReceiver(r: CastProtocol.Incoming.Receiver): List<CastMessage> {
        if (state == State.Launching && r.appId == CastProtocol.DEFAULT_MEDIA_RECEIVER && r.transportId != null) {
            transport = r.transportId; appSession = r.sessionId
            state = State.Loading
            return listOf(
                CastProtocol.connect(r.transportId),
                CastProtocol.load(nextId(), r.transportId, job.url, job.contentType, job.live, job.title,
                    job.imageUrl, job.startSeconds),
            )
        }
        // Outro app tomou o aparelho no meio da transmissão (alguém usou o celular): acabou para nós.
        if ((state is State.Playing || state == State.Loading) && r.appId != CastProtocol.DEFAULT_MEDIA_RECEIVER) {
            state = State.Ended
        }
        return emptyList()
    }

    private fun onMedia(m: CastProtocol.Incoming.Media) {
        mediaSession = m.mediaSessionId
        state = when (m.state) {
            "PLAYING" -> State.Playing(false, false, m.currentTime, m.duration)
            "PAUSED" -> State.Playing(true, false, m.currentTime, m.duration)
            "BUFFERING" -> State.Playing(false, true, m.currentTime, m.duration)
            "IDLE" -> when (m.idleReason) {
                "FINISHED" -> State.Finished
                "ERROR" -> State.Failed("ERROR")
                "CANCELLED", "INTERRUPTED" -> State.Ended
                else -> state   // IDLE sem motivo vem antes do LOAD terminar: continua carregando
            }
            else -> state
        }
    }

    fun fail(reason: String) { if (state !is State.Failed && state != State.Ended) state = State.Failed(reason) }

    // ---- controles: só valem com mídia carregada; senão não mandam nada ----
    private fun ctl(f: (Int, String, Long) -> CastMessage): List<CastMessage> {
        val t = transport; val s = mediaSession
        return if (t != null && s != null && state is State.Playing) listOf(f(nextId(), t, s)) else emptyList()
    }
    fun play() = ctl { id, t, s -> CastProtocol.play(id, t, s) }
    fun pause() = ctl { id, t, s -> CastProtocol.pause(id, t, s) }
    fun seekTo(seconds: Double) = ctl { id, t, s -> CastProtocol.seek(id, t, s, seconds) }
    fun setVolume(level: Double?, muted: Boolean?) =
        if (state == State.Idle) emptyList() else listOf(CastProtocol.setVolume(nextId(), level, muted))

    /** Parar de transmitir: encerra o app no aparelho (volta para a tela de repouso dele). */
    fun stopCasting(): List<CastMessage> {
        val s = appSession
        val out = if (s != null) listOf(CastProtocol.stopApp(nextId(), s)) else emptyList()
        state = State.Ended
        return out
    }
}
