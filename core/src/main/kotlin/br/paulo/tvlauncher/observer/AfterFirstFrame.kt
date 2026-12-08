package br.paulo.tvlauncher.observer

import android.os.Handler
import android.os.Looper

/**
 * Trabalho que pode esperar a HOME aparecer (08/12/2026, boot na Sala). No boot, o serviço de teclas pede a nossa HOME
 * e só depois liga painel, MCP, túnel e vigias (1,2 s na fila principal); a tela da HOME só nasce quando a fila
 * esvazia, então a HOME do Google ficava esses segundos a mais na frente. Com isto o resto espera o 1º quadro da HOME
 * (ou [run] com teto, se a HOME não desenhar: tela apagada). Tudo na thread principal.
 */
object AfterFirstFrame {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val gate = FirstFrameGate { atrasoMs, bloco -> main.postDelayed(bloco, atrasoMs) }

    /** Roda [bloco] depois do 1º quadro da HOME, ou em [tetoMs] no máximo. HOME já desenhada: roda agora. */
    fun run(tetoMs: Long, bloco: () -> Unit) = gate.run(tetoMs, bloco)

    /** O 1º quadro da HOME saiu (StartupTrace.primeiroQuadro). */
    fun release() = gate.release()
}

/** A regra, sem Android (FirstFrameGateTest). [post] agenda um bloco na fila principal depois de N ms. */
class FirstFrameGate(private val post: (Long, () -> Unit) -> Unit) {
    private var desenhada = false
    private val esperando = ArrayList<() -> Unit>()

    @Synchronized fun run(tetoMs: Long, bloco: () -> Unit) {
        if (desenhada) { bloco(); return }
        var feito = false
        val umaVez: () -> Unit = { if (!feito) { feito = true; bloco() } }
        esperando += umaVez
        post(tetoMs) { if (tirar(umaVez)) umaVez() }
    }

    @Synchronized private fun tirar(b: () -> Unit): Boolean = esperando.remove(b)

    /** Solta tudo pela fila (não dentro do quadro: o quadro da HOME não espera por eles). */
    fun release() {
        val soltos = synchronized(this) { desenhada = true; esperando.toList().also { esperando.clear() } }
        for (b in soltos) post(0L, b)
    }
}
