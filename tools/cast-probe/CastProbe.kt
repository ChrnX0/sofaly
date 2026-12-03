package br.paulo.tvlauncher.cast

import java.text.SimpleDateFormat
import java.util.Date

/**
 * Sonda de teste do cliente Cast contra um aparelho REAL (Chromecast da Sala), rodando num PC com JDK. Não faz parte do app.
 * Uso: java -jar castprobe.jar <ip> [url-do-video] [--require-chain] [--segundos N] [--port 8009]
 * Mostra, com hora: identidade (impressão do certificado do aparelho e se a cadeia chegou à raiz Cast), cada mensagem
 * enviada/recebida, o requestId dos MEDIA_STATUS e o intervalo entre PING e PONG. Para sozinha ao fim, mandando STOP.
 * Só use no Chromecast da Sala (nunca o do Quarto dos pais).
 */
private const val VIDEO_PADRAO = "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/360/Big_Buck_Bunny_360_10s_1MB.mp4"
private val fmt = SimpleDateFormat("HH:mm:ss.SSS")
private fun out(s: String) = println("${fmt.format(Date())} $s")

fun main(args: Array<String>) {
    System.setOut(java.io.PrintStream(System.out, true, "UTF-8"))
    val pos = args.filter { !it.startsWith("--") }
    val host = pos.getOrNull(0) ?: run { System.err.println("uso: castprobe <ip> [url] [--require-chain] [--segundos N] [--port P]"); return }
    val url = pos.getOrNull(1)?.takeIf { it.startsWith("http") } ?: VIDEO_PADRAO
    fun opt(n: String) = args.indexOf(n).let { if (it >= 0) args.getOrNull(it + 1) else null }
    val segundos = opt("--segundos")?.toIntOrNull() ?: 25
    val port = opt("--port")?.toIntOrNull() ?: 8009
    val requireChain = "--require-chain" in args

    val pins = MemoryCastPins()
    lateinit var runner: CastRunner
    lateinit var session: CastSession
    var lastPong = 0L
    val conn = CastConnection(host, port, "probe", pins,
        onMessage = { m ->
            val inc = CastProtocol.parse(m)
            val pongGap = lastPong; if (inc is CastProtocol.Incoming.Pong) lastPong = System.currentTimeMillis()
            val extra = when (inc) {
                is CastProtocol.Incoming.Media -> " estado=${inc.state} mediaSessionId=${inc.mediaSessionId} requestId=${inc.requestId} contentId=${inc.contentId} t=${inc.currentTime} dur=${inc.duration} idle=${inc.idleReason}"
                is CastProtocol.Incoming.Receiver -> " app=${inc.appId} transport=${inc.transportId} session=${inc.sessionId}"
                is CastProtocol.Incoming.Pong -> " (${if (pongGap == 0L) "primeiro" else "${System.currentTimeMillis() - pongGap} ms desde o PONG anterior"})"
                is CastProtocol.Incoming.Failure -> " ${inc.kind} requestId=${inc.requestId}"
                else -> ""
            }
            out("RX ${m.source}->${m.destination} ${m.namespace.substringAfterLast('.')} ${inc.javaClass.simpleName}$extra")
            if (inc is CastProtocol.Incoming.Media || inc is CastProtocol.Incoming.Receiver || inc is CastProtocol.Incoming.Failure) out("   raw: ${m.payload.take(400)}")
            runner.onMessage(m, System.currentTimeMillis())
            out("   estado da sessão: ${session.state}")
        },
        onClosed = { out("conexão fechada: $it") },
        pingMs = 5_000, silenceMs = 15_000, connectMs = 5_000,
        requireCastChain = requireChain, log = { out(it) })
    val link = object : CastLink {
        override fun send(m: CastMessage) {
            out("TX ${m.source}->${m.destination} ${m.namespace.substringAfterLast('.')} ${m.payload.take(300)}")
            conn.send(m)
        }
        override fun close() = conn.close()
    }
    session = CastSession(CastSession.Job(url, if (url.endsWith(".m3u8")) "application/x-mpegURL" else "video/mp4", title = "Sonda Sofaly"))
    runner = CastRunner(session, link)
    try {
        out("conectando em $host:$port (exigir cadeia Cast: $requireChain)")
        conn.connect()
        out("TLS + deviceauth ok; pino fixado=${pins.get("probe")?.take(23)}…")
        runner.start(System.currentTimeMillis())
        val fim = System.currentTimeMillis() + segundos * 1000L
        while (System.currentTimeMillis() < fim && session.state.let { it !is CastSession.State.Failed && it != CastSession.State.Ended && it != CastSession.State.Finished }) {
            Thread.sleep(1000); runner.tick(System.currentTimeMillis())
        }
        out("fim do teste; estado final: ${session.state}; parando (STOP)")
        runner.stop(System.currentTimeMillis()); Thread.sleep(1500)
    } catch (e: Exception) {
        out("ERRO: ${e.javaClass.simpleName}: ${e.message}")
    } finally { conn.close() }
    System.exit(0)
}
