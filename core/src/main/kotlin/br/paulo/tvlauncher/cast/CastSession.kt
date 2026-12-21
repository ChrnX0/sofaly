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
        /** Legenda externa já em WebVTT, servida pela TV ([CastSubtitle]); null = sem legenda. */
        val subtitle: Subtitle? = null,
    )

    /** [url] aponta para WebVTT com CORS (o receptor lê por XHR); [language] em BCP-47 ("pt-BR") ou null; [name] é o nome mostrado. */
    data class Subtitle(val url: String, val language: String? = null, val name: String? = null)

    sealed class State {
        object Idle : State() { override fun toString() = "Idle" }
        object Launching : State() { override fun toString() = "Launching" }
        object Loading : State() { override fun toString() = "Loading" }
        data class Playing(val paused: Boolean, val buffering: Boolean, val position: Double?, val duration: Double?) : State()
        /** Cancelado antes do app subir: esperando o RECEIVER_STATUS para mandar STOP (cast-8). */
        object Stopping : State() { override fun toString() = "Stopping" }
        object Finished : State() { override fun toString() = "Finished" }
        data class Failed(val reason: String) : State()
        object Ended : State() { override fun toString() = "Ended" }
    }

    var state: State = State.Idle
        private set
    private var requestId = 0
    private var transport: String? = null
    private var appSession: String? = null
    private var mediaSession: Long? = null
    private var stopSent = false
    private var launchId = 0
    private var loadId = 0

    /** Último erro de um comando de controle (pausa, seek, volume) que NÃO derrubou a transmissão (cast-4). */
    var controlError: String? = null
        private set

    private fun nextId() = ++requestId

    fun start(): List<CastMessage> {
        check(state == State.Idle) { "sessão já iniciada" }
        state = State.Launching
        launchId = nextId()
        return listOf(CastProtocol.connect(CastProtocol.PLATFORM), CastProtocol.launch(launchId))
    }

    fun onMessage(m: CastMessage): List<CastMessage> = withCleanup(handle(m))

    private fun handle(m: CastMessage): List<CastMessage> {
        if (state is State.Failed || state == State.Ended || state == State.Finished) return emptyList()
        return when (val inc = CastProtocol.parse(m)) {
            is CastProtocol.Incoming.Ping -> listOf(CastProtocol.pong())
            // Receptor fechou antes de a mídia tocar (ex.: formato que ele não abre): é falha, não fim — senão ninguém fica sabendo.
            is CastProtocol.Incoming.Closed -> { state = if (state == State.Launching || state == State.Loading) State.Failed("CLOSED") else State.Ended; emptyList() }
            is CastProtocol.Incoming.Receiver -> onReceiver(inc)
            is CastProtocol.Incoming.Media -> { onMedia(inc, m.source); emptyList() }
            is CastProtocol.Incoming.Failure -> { onFailure(inc); emptyList() }
            else -> emptyList()
        }
    }

    /**
     * Fim por conta própria (vídeo acabou, erro do app/carregamento): manda STOP do app para o aparelho voltar à tela
     * dele em vez de ficar parado no receptor (visto no Chromecast da Sala em 03/12/2026: a conexão fechava antes do STOP e o
     * mediashell ficava aberto). NÃO manda STOP quando outro app tomou o aparelho ([State.Ended]): derrubaria o app dos outros.
     */
    private fun withCleanup(out: List<CastMessage>): List<CastMessage> =
        if (!stopSent && appSession != null && (state == State.Finished || state is State.Failed)) { stopSent = true; out + CastProtocol.stopApp(nextId(), appSession!!) } else out

    /** Para quando a sessão acabou por prazo ou queda ([fail]): o STOP que ainda dá para tentar mandar. */
    fun cleanupStop(): List<CastMessage> = withCleanup(emptyList())

    /**
     * cast-4: erro só derruba a sessão se for de uma resposta ao LAUNCH ou ao LOAD (ou sem id enquanto ainda
     * subindo/carregando). Erro de pausa, seek ou volume, ou de outro remetente, só fica em [controlError].
     */
    private fun onFailure(f: CastProtocol.Incoming.Failure) {
        val mine = f.requestId == launchId || f.requestId == loadId && loadId != 0
        val startingWithoutId = f.requestId == null && (state == State.Launching || state == State.Loading)
        if (state == State.Stopping) return
        if (mine || startingWithoutId) state = State.Failed(f.kind) else controlError = f.kind
    }

    private fun onReceiver(r: CastProtocol.Incoming.Receiver): List<CastMessage> {
        if (state == State.Stopping) {
            if (r.appId == CastProtocol.DEFAULT_MEDIA_RECEIVER && r.sessionId != null) {
                state = State.Ended
                return listOf(CastProtocol.stopApp(nextId(), r.sessionId))
            }
            return emptyList()
        }
        if (state == State.Launching && r.appId == CastProtocol.DEFAULT_MEDIA_RECEIVER && r.transportId != null) {
            transport = r.transportId; appSession = r.sessionId
            state = State.Loading
            loadId = nextId()
            return listOf(
                CastProtocol.connect(r.transportId),
                CastProtocol.load(loadId, r.transportId, job.url, job.contentType, job.live, job.title,
                    job.imageUrl, job.startSeconds, subtitle = job.subtitle),
            )
        }
        // Outro app tomou o aparelho no meio da transmissão (alguém usou o celular): acabou para nós.
        if ((state is State.Playing || state == State.Loading) && r.appId != CastProtocol.DEFAULT_MEDIA_RECEIVER) {
            state = State.Ended
        }
        return emptyList()
    }

    /**
     * cast-5: só vale status da NOSSA mídia. Enquanto não há mídia ligada, liga na resposta ao nosso LOAD
     * (requestId == loadId) ou na que traz a nossa URL; depois ignora qualquer outro mediaSessionId (o item antigo
     * que o aparelho já tocava, ou outro remetente) e mensagens que não vêm do transportId do app.
     */
    private fun onMedia(m: CastProtocol.Incoming.Media, source: String) {
        if (state == State.Stopping) return
        val t = transport
        if (t != null && source != t) return
        val bound = mediaSession
        if (bound == null) {
            val ours = (loadId != 0 && m.requestId == loadId) || m.contentId == job.url
            if (!ours) return
            mediaSession = m.mediaSessionId
        } else if (m.mediaSessionId != bound) return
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

    /**
     * Parar de transmitir: encerra o app no aparelho (volta para a tela de repouso dele).
     * cast-8: cancelado ainda em Launching (LAUNCH já foi, sessionId ainda não veio), vira [State.Stopping] e o STOP
     * sai quando o RECEIVER_STATUS chegar; quem chama dá um prazo curto e então [abandonStop].
     */
    fun stopCasting(): List<CastMessage> {
        val s = appSession
        if (s == null && state == State.Launching) { state = State.Stopping; return emptyList() }
        val t = transport; val m = mediaSession
        // Primeiro a mídia, depois o app: a rádio seguia tocando no receptor depois do STOP do app (Sala 03/12/2026).
        val out = buildList {
            if (s != null && t != null && m != null) add(CastProtocol.stopMedia(nextId(), t, m))
            if (s != null) add(CastProtocol.stopApp(nextId(), s))
        }
        state = State.Ended
        return out
    }

    /** Prazo do STOP pendente acabou sem o aparelho dizer qual app subiu: desiste. */
    fun abandonStop() { if (state == State.Stopping) state = State.Ended }
}
