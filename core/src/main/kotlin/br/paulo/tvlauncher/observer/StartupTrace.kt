package br.paulo.tvlauncher.observer

import android.os.Process
import android.os.SystemClock

/**
 * Abertura a frio em etapas (03/12/2026). O DesempenhoTv já mede da criação da HOME ao 1º quadro; faltava o antes (do
 * processo nascer ao onCreate do app e ao da HOME) e o meio (quanto cada parte do onCreate leva). Cada etapa anota o
 * instante desde o nascimento do processo; o 1º quadro da HOME fecha a lista (aberturas seguintes não contam: não são a
 * frio). adb: `EXTRAS --es o abertura`. Fica só na memória do processo e custa uma leitura do relógio por etapa.
 */
object StartupTrace {
    private const val MAX = 40
    private val marcas = ArrayList<Pair<String, Long>>()
    @Volatile private var fechada = false

    /** Milissegundos desde o processo nascer (o relógio que o Android usa para o "Displayed" do am start). */
    private fun agora(): Long = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()

    fun marcar(etapa: String) {
        if (fechada) return
        val t = agora()
        synchronized(marcas) { if (marcas.size < MAX) marcas += etapa to t }
    }

    /** O 1º quadro da HOME: a última etapa da abertura a frio. */
    fun primeiroQuadro() { marcar("home_1o_quadro"); fechada = true }

    fun relatorio(): String = texto(synchronized(marcas) { marcas.toList() }, fechada)

    /** Puro (StartupTraceTest): cada etapa com o instante e quanto levou desde a anterior. */
    fun texto(m: List<Pair<String, Long>>, completa: Boolean): String {
        if (m.isEmpty()) return "sem etapas (o processo não abriu a HOME a frio)"
        val linhas = m.mapIndexed { i, (n, t) -> "%-24s %6d ms  (+%d)".format(n, t, t - (if (i == 0) 0L else m[i - 1].second)) }
        return (if (completa) "" else "abertura ainda sem o 1º quadro da HOME\n") + linhas.joinToString("\n")
    }
}
