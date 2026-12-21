package br.paulo.tvlauncher.cast

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Uma transmissão do Sofaly para um Chromecast / TV com Cast: conecta, sobe o receptor padrão, manda o vídeo e avisa
 * cada mudança de estado até acabar. Lógica pura (sem Android), testada com um aparelho de mentira.
 * Porquê: [CastSession] (o roteiro) e [CastRunner] (os prazos) precisam de alguém que ligue a conexão, o relógio de 1 s e
 * a tela; sem isso cada tela repetiria esse fio e erraria o fechamento.
 * Para quê: o botão "Transmitir para a TV" do player chama [start] e mostra os estados; [stop] encerra o app na TV.
 * Como: uma thread conecta e faz o tique de 1 s; mensagens do aparelho entram pelo [CastRunner]; [onState] roda em
 * thread de fundo e só quando o estado muda. Pino do certificado trocado = [identityChanged] (a tela avisa o dono).
 * Liga com: [CastCompat] (quem chama decide antes se vale), [CastConnection] (a conexão real), [CastFinder] (acha o aparelho).
 */
class CastSender(
    job: CastSession.Job,
    private val dial: (onMessage: (CastMessage) -> Unit, onClosed: (String) -> Unit) -> Dial,
    private val onState: (CastSession.State) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val tickMs: Long = 1_000,
) {
    /** Uma conexão que ainda vai ser aberta; [CastConnection] é uma. */
    interface Dial : CastLink { fun connect() }

    private val session = CastSession(job)
    private val stopped = AtomicBoolean(false)
    @Volatile private var runner: CastRunner? = null
    @Volatile private var link: Dial? = null
    private var last: CastSession.State? = null

    /**
     * Toda escrita no socket feita a pedido de quem chama (parar, pausar, volume) sai por aqui, nunca na thread do chamador:
     * o receiver do painel roda na thread principal e a escrita falhava com NetworkOnMainThreadException, então o STOP nunca
     * saía e a rádio seguia tocando no receptor (Sala 03/12/2026). Uma só thread mantém a ordem dos comandos.
     */
    private fun off(job: () -> Unit) { try { io.execute(job) } catch (_: java.util.concurrent.RejectedExecutionException) { /* sessão já acabou */ } }
    private val io by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "cast-io").apply { isDaemon = true } } }

    /** O aparelho apresentou outra identidade que a guardada: não enviamos nada (só o dono na TV pode fixar de novo). */
    @Volatile var identityChanged = false
        private set

    val state: CastSession.State get() = session.state

    /** Por que o STOP não saiu (conexão já morta), para o diário do :ui. */
    val stopError: String? get() = runner?.stopError

    fun start() {
        Thread({ run() }, "cast-send").apply { isDaemon = true; start() }
    }

    /**
     * Rede de segurança da thread de envio: o aparelho pode largar a conexão logo depois de conectar (o primeiro envio
     * levanta IOException) ou a criação da conexão pode falhar. Antes disso matava a thread sem aviso: o estado ficava em
     * "enviando" para sempre, com o som desta TV já pausado e o app sujeito a cair pelo erro sem tratamento.
     */
    private fun run() {
        try {
            executar()
        } catch (e: Exception) {
            if (!over(session.state)) session.fail(e.message ?: e.javaClass.simpleName)
            runCatching { link?.close() }
            publish()
            io.shutdown()
        }
    }

    private fun executar() {
        val l = dial({ m -> runner?.onMessage(m, clock()); publish() }, { r -> runner?.connectionLost(r); publish() })
        val rn = CastRunner(session, l)
        link = l; runner = rn
        try {
            l.connect()
        } catch (e: Exception) {
            identityChanged = e is CastPinMismatch
            session.fail(e.message ?: e.javaClass.simpleName); publish()
            io.shutdown() // um stop() antes da falha já criou a thread cast-io: sem isto ela fica ociosa para sempre
            return
        }
        synchronized(this) { if (!stopped.get()) rn.start(clock()) else { session.stopCasting(); l.close() } }
        publish()
        while (!over(session.state) || rn.closing()) {
            try { Thread.sleep(tickMs) } catch (e: InterruptedException) { break }
            rn.tick(clock()); publish()
        }
        io.shutdown()
    }

    /** Encerra o app na TV (volta para a tela de repouso dela) e fecha a conexão. Pode ser chamado de qualquer thread. */
    fun stop() {
        synchronized(this) {
            if (!stopped.compareAndSet(false, true)) return
            runner?.takeIf { link != null }?.let { rn -> if (session.state != CastSession.State.Idle) off { rn.stop(clock()) } }
        }
        publish()
    }

    fun pause() = control(session.pause())
    fun play() = control(session.play())
    fun seekTo(seconds: Double) = control(session.seekTo(seconds))
    fun setVolume(level: Double?, muted: Boolean?) = control(session.setVolume(level, muted))

    private fun control(msgs: List<CastMessage>) {
        val l = link ?: return
        if (msgs.isNotEmpty()) off { msgs.forEach { runCatching { l.send(it) } } }
    }

    @Synchronized private fun publish() {
        val s = session.state
        if (s == last) return
        last = s
        onState(s)
    }

    private fun over(s: CastSession.State) = s is CastSession.State.Failed || s == CastSession.State.Ended || s == CastSession.State.Finished
}
