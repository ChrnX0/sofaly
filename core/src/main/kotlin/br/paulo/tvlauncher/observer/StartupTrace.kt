package br.paulo.tvlauncher.observer

import android.os.Looper
import android.os.Process
import android.os.SystemClock

/**
 * Abertura a frio em etapas (03/12/2026). O DesempenhoTv já mede da criação da HOME ao 1º quadro; faltava o antes (do
 * processo nascer ao onCreate do app e ao da HOME) e o meio (quanto cada parte do onCreate leva). Cada etapa anota o
 * instante desde o nascimento do processo; o 1º quadro da HOME fecha a lista (aberturas seguintes não contam: não são a
 * frio). adb: `EXTRAS --es o abertura`. Fica só na memória do processo e custa uma leitura do relógio por etapa.
 */
object StartupTrace {
    private const val MAX = 60
    /** Mensagem da fila principal que levou isto ou mais vira etapa ("fila ..."): é o que segura a HOME entre etapas. */
    private const val FILA_LENTA_MS = 40L
    /** A vigia da fila desliga sozinha depois disto, mesmo sem HOME (processo que subiu só pelo serviço, tela apagada). */
    private const val FILA_TETO_MS = 20_000L
    @Volatile private var vigiandoFila = false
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
    fun primeiroQuadro() { marcar("home_1o_quadro"); fechada = true; pararFila(); AfterFirstFrame.release() }

    /**
     * Abertura a frio, parte 2 (04/12/2026): entre o fim do onCreate do app e o da HOME havia 1,9 s sem etapa. Esta vigia
     * anota cada mensagem da fila principal que leva [FILA_LENTA_MS] ou mais (quem é e quanto levou), até o 1º quadro da
     * HOME ou [FILA_TETO_MS]. Assim o relatório diz se o buraco é trabalho nosso na fila (serviço de acessibilidade,
     * receivers, posts) ou espera do sistema. Custa montar a linha de log de cada mensagem só nesses segundos.
     */
    fun vigiarFila() {
        if (fechada || vigiandoFila) return
        vigiandoFila = true
        var inicio = 0L
        var linha = ""
        Looper.getMainLooper().setMessageLogging { s ->
            if (s.startsWith(">>>>>")) { inicio = SystemClock.uptimeMillis(); linha = s }
            else if (s.startsWith("<<<<<")) {
                val dur = SystemClock.uptimeMillis() - inicio
                if (dur >= FILA_LENTA_MS) marcar("fila ${resumoMensagem(linha)} ${dur}ms")
                if (agora() > FILA_TETO_MS) pararFila()
            }
        }
    }

    private fun pararFila() {
        if (!vigiandoFila) return
        vigiandoFila = false
        Looper.getMainLooper().setMessageLogging(null)
    }

    /**
     * Puro (StartupTraceTest): da linha do Looper (">>>>> Dispatching to Handler (android.app.ActivityThread$H) {abc}
     * null: 159") tira o curto: classe do Handler, quem roda (callback) e o código. Os códigos do ActivityThread ganham nome.
     */
    fun resumoMensagem(linha: String): String {
        val h = Regex("Handler \\(([^)]+)\\)").find(linha)?.groupValues?.get(1)?.substringAfterLast('.') ?: "?"
        val resto = linha.substringAfter("} ", "")
        val cb = resto.substringBeforeLast(": ").substringBefore('@').substringAfterLast('.').takeIf { it.isNotEmpty() && it != "null" }
        val what = resto.substringAfterLast(": ", "").trim().toIntOrNull()
        val nome = if (h == "ActivityThread${'$'}H") NOMES_ACTIVITY_THREAD[what] else null
        return listOfNotNull(h, cb, nome ?: what?.toString()).joinToString(" ")
    }

    private val NOMES_ACTIVITY_THREAD = mapOf(
        110 to "bind_application", 113 to "receiver", 114 to "create_service", 115 to "service_args", 116 to "stop_service",
        121 to "bind_service", 122 to "unbind_service", 145 to "install_provider", 159 to "transacao_tela",
    )

    fun relatorio(): String = texto(synchronized(marcas) { marcas.toList() }, fechada)

    /** Puro (StartupTraceTest): cada etapa com o instante e quanto levou desde a anterior. */
    fun texto(m: List<Pair<String, Long>>, completa: Boolean): String {
        if (m.isEmpty()) return "sem etapas (o processo não abriu a HOME a frio)"
        val linhas = m.mapIndexed { i, (n, t) -> "%-24s %6d ms  (+%d)".format(n, t, t - (if (i == 0) 0L else m[i - 1].second)) }
        return (if (completa) "" else "abertura ainda sem o 1º quadro da HOME\n") + linhas.joinToString("\n")
    }
}
