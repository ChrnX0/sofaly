package br.paulo.tvlauncher.observer

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager
import android.view.FrameMetrics
import br.paulo.tvlauncher.home.HomeDrawDebug
import java.io.File

/**
 * Pede ao sistema CPU mais rápida para os quadros da HOME (Android 12+, PerformanceHintManager), 07/12/2026.
 *
 * Trace da Sala (v490941, 16 setas): a RenderThread fica RODANDO 10,8 ms dos 12,4 ms de um quadro de tela cheia, e
 * 61% desse tempo a CPU está em 1 GHz ou menos (só 6% no máximo, 1,9 GHz). O governador (schedutil) não sobe a
 * frequência a tempo porque o trabalho vem em rajadas. A HOME não usa sessão de dica (dumpsys performance_hint: "HAL
 * Support: true", nenhuma sessão ativa), então criamos uma para a thread da tela e a RenderThread e contamos a cada
 * quadro quanto o trabalho levou: acima do alvo, o sistema sobe a frequência.
 *
 * Peça "dica_cpu" do [HomeDrawDebug]: desligada pelo adb para o A/B (`home_pecas --es desligar dica_cpu`).
 */
object RenderHint {
    const val PECA = "dica_cpu"

    /** Alvo do trabalho de um quadro: metade de uma batida de 60 Hz, para o quadro chegar à tela uma batida antes. */
    const val ALVO_NS = 8_000_000L

    @Volatile private var sessao: Any? = null   // PerformanceHintManager.Session (só existe no Android 12+)
    @Volatile private var pedido: Pair<Context, Int>? = null   // app e thread da tela, até o 1º quadro

    /**
     * Na thread da tela (onResume da HOME). A sessão só nasce no 1º quadro: na 1ª abertura a RenderThread ainda não
     * existe aqui.
     */
    fun ligar(a: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || PECA in HomeDrawDebug.desligadas || sessao != null) return
        pedido = a.applicationContext to android.os.Process.myTid()
    }

    private fun criar(): Any? {
        val (app, tela) = pedido ?: return null
        pedido = null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val tids = (listOf(tela) + tidsPorNome(File("/proc/self/task"), "RenderThread")).distinct()
        return runCatching {
            (app.getSystemService(Context.PERFORMANCE_HINT_SERVICE) as? PerformanceHintManager)?.createHintSession(tids.toIntArray(), ALVO_NS)
        }.getOrNull().also { sessao = it }
    }

    /** Chamado pela thread dos quadros ([DesempenhoTv]) a cada quadro da HOME. */
    fun quadro(m: FrameMetrics) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val s = sessao ?: criar() ?: return
        val ns = trabalhoNs(
            m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION), m.getMetric(FrameMetrics.ANIMATION_DURATION),
            m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION), m.getMetric(FrameMetrics.DRAW_DURATION),
            m.getMetric(FrameMetrics.SYNC_DURATION), m.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION),
            m.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION))
        if (ns > 0) synchronized(s) { runCatching { (s as PerformanceHintManager.Session).reportActualWorkDuration(ns) } }
    }

    /** Redução A/B do [HomeDrawDebug]: avisar a subida de trabalho a cada passo da cruz ([subir]). */
    const val SUBIR = "subir_cpu"

    /**
     * Um passo da cruz vai começar (troca de mundo ▲▼, ◀▶): pede a CPU alta já, antes do 1º quadro, em vez de esperar o
     * governador notar pelos quadros lentos. Só com a redução "subir_cpu" ligada pelo adb, até o A/B na Sala dizer se vale.
     * O sendHint(CPU_LOAD_UP) do Android não é API pública (a CI não compila); o caminho público é contar um quadro que
     * passou do alvo ([SUBIR_NS], uma batida inteira de 60 Hz): o sistema sobe a frequência para trazer o próximo ao alvo.
     */
    fun subir() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || SUBIR !in HomeDrawDebug.reducoes) return
        val s = sessao ?: return
        // A sessão não é segura entre threads (doc do Android): quadro() vem da thread dos quadros, subir() da tela.
        synchronized(s) { runCatching { (s as PerformanceHintManager.Session).reportActualWorkDuration(SUBIR_NS) } }
    }

    /** O "quadro atrasado" que [subir] conta: o dobro do alvo, uma batida inteira de 60 Hz. */
    const val SUBIR_NS = 2 * ALVO_NS

    fun desligar() {
        pedido = null
        val s = sessao ?: return
        sessao = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { (s as PerformanceHintManager.Session).close() }
    }

    /** O trabalho de CPU do quadro: as etapas da thread da tela e da RenderThread, sem a espera pelo vsync. Puro. */
    fun trabalhoNs(vararg etapas: Long): Long = etapas.filter { it > 0 }.sum()

    /** Ids das threads deste processo com esse nome (/proc/self/task/<tid>/comm). Puro sobre a pasta (RenderHintTest). */
    fun tidsPorNome(tarefas: File, nome: String): List<Int> =
        tarefas.listFiles().orEmpty().mapNotNull { d ->
            val tid = d.name.toIntOrNull() ?: return@mapNotNull null
            tid.takeIf { runCatching { File(d, "comm").readText().trim() }.getOrNull() == nome }
        }.sorted()
}
