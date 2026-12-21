package br.paulo.tvlauncher.observer

import android.content.Context
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import java.io.File

/**
 * Abertura a frio em etapas (03/12/2026). O DesempenhoTv já mede da criação da HOME ao 1º quadro; faltava o antes (do
 * processo nascer ao onCreate do app e ao da HOME) e o meio (quanto cada parte do onCreate leva). Cada etapa anota o
 * instante desde o nascimento do processo; o 1º quadro da HOME fecha a lista (aberturas seguintes não contam: não são a
 * frio). adb: `EXTRAS --es o abertura`. Fica só na memória do processo e custa uma leitura do relógio por etapa.
 */
object StartupTrace {
    private const val MAX = 80
    /** Mensagem da fila principal que levou isto ou mais vira etapa ("fila ..."): é o que segura a HOME entre etapas. */
    private const val FILA_LENTA_MS = 40L
    /** A vigia da fila desliga sozinha depois disto, mesmo sem HOME (processo que subiu só pelo serviço, tela apagada). */
    private const val FILA_TETO_MS = 20_000L
    @Volatile private var vigiandoFila = false
    /**
     * Depois do 1º quadro (11/12/2026): no reboot medido a thread da tela travou ~3,3 s em +7 s (Davey 3361 ms), depois do
     * 1º quadro (+5,8 s) e antes do rótulo da cruz, fora das etapas. A vigia segue até [FILA_TETO_MS] e anota aqui (e no
     * logcat, tag [TAG], para alinhar com as marcas "boot:" da voz) só as mensagens deste tamanho ou maiores.
     */
    private const val DEPOIS_LENTA_MS = 100L
    private const val TAG = "TvLauncher.Abertura"
    private val depois = ArrayList<Pair<String, Long>>()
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
    fun primeiroQuadro() { marcar("home_1o_quadro"); fechada = true; AfterFirstFrame.release() }

    /**
     * Abertura a frio, parte 3 (11/12/2026): o 1º quadro da HOME é uma mensagem de 170-216 ms na fila principal, sem
     * dizer o quê. As fases que o próprio Android mede para esse quadro (FrameMetrics) viram etapas com o instante em que
     * cada uma terminou: animação, medir+layout, gravar o desenho, sync (subir bitmaps/texturas), comandos e troca.
     * Chamado com as medidas do 1º quadro, antes de [primeiroQuadro].
     */
    fun partesDoQuadro(m: FrameMetrics) {
        if (fechada || android.os.Build.VERSION.SDK_INT < 26) return
        val inicio = m.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
        // GPU (Android 12+): quanto a GPU levou com o quadro depois da troca; o resto até "home_1o_quadro" é a entrega do aviso.
        val gpu = if (android.os.Build.VERSION.SDK_INT >= 31) listOf("q_gpu" to FrameMetrics.GPU_DURATION) else emptyList()
        val partes = (partesEmOrdem + gpu).map { (nome, id) -> nome to m.getMetric(id) }
        val base = Process.getStartUptimeMillis()
        val linhas = instantesDasPartes(inicio, partes, base)
        synchronized(marcas) { for (l in linhas) if (marcas.size < MAX) marcas += l }
    }

    private val partesEmOrdem = listOf(
        "q_espera" to FrameMetrics.UNKNOWN_DELAY_DURATION, "q_entrada" to FrameMetrics.INPUT_HANDLING_DURATION,
        "q_animacao" to FrameMetrics.ANIMATION_DURATION, "q_medir_layout" to FrameMetrics.LAYOUT_MEASURE_DURATION,
        "q_gravar_desenho" to FrameMetrics.DRAW_DURATION, "q_sync" to FrameMetrics.SYNC_DURATION,
        "q_comandos" to FrameMetrics.COMMAND_ISSUE_DURATION, "q_troca" to FrameMetrics.SWAP_BUFFERS_DURATION,
    )

    /**
     * Puro (StartupTraceTest): de onde o quadro começou (nanos do relógio de uptime) e quanto cada fase levou (nanos), o
     * instante em ms desde o processo nascer em que cada fase terminou; o nome leva a duração ("q_sync 41ms").
     */
    fun instantesDasPartes(inicioNs: Long, partes: List<Pair<String, Long>>, inicioProcessoMs: Long): List<Pair<String, Long>> {
        var t = inicioNs
        return partes.map { (nome, ns) ->
            val d = ns.coerceAtLeast(0)
            t += d
            "$nome ${d / 1_000_000}ms" to (t / 1_000_000 - inicioProcessoMs)
        }
    }

    /** Liga/desliga a amostragem da próxima abertura a frio (adb: `EXTRAS --es o abertura_amostrar --ez ligar true`). */
    const val FLAG_AMOSTRAR = "amostrar_abertura"
    private const val AMOSTRA_MS = 2L
    private val amostras = HashMap<String, Int>()
    @Volatile private var amostrando = false

    /**
     * Amostragem da pilha da thread principal (11/12/2026), só com o arquivo [FLAG_AMOSTRAR] presente (conferido na thread da amostra): a cada
     * [AMOSTRA_MS] uma foto da pilha até o 1º quadro. Cada foto conta para a folha (o que a thread fazia) e para o 1º
     * código nosso nela; o relatório da abertura lista os mais vistos (contagem × [AMOSTRA_MS] ≈ ms). As fotos pausam a
     * thread principal por um instante, então a abertura medida com ela ligada fica um pouco mais lenta: compare só
     * aberturas com ela desligada.
     */
    fun amostrar(c: Context) {
        if (fechada || amostrando) return
        amostrando = true
        val principal = Looper.getMainLooper().thread
        Thread({
            // O arquivo é conferido aqui, fora da thread da tela (sem disco nela, nem um stat).
            if (!File(c.filesDir, FLAG_AMOSTRAR).exists()) return@Thread
            // Segue depois do 1º quadro até o teto (fase "[depois ...]"): a trava do reboot de 11/12 veio depois dele.
            while (agora() < FILA_TETO_MS) {
                val pilha = principal.stackTrace
                val noQuadro = pilha.any { it.className == "android.view.Choreographer" && it.methodName == "doFrame" }
                val chaves = chavesDaPilha(pilha.map { it.className to it.methodName }, fase(noQuadro, fechada))
                synchronized(amostras) { for (k in chaves) amostras[k] = (amostras[k] ?: 0) + 1 }
                try { Thread.sleep(AMOSTRA_MS) } catch (_: InterruptedException) { break }
            }
        }, "amostra-abertura").apply { isDaemon = true; priority = Thread.MAX_PRIORITY }.start()
    }

    /** Puro (StartupTraceTest): a fase da amostra, antes ou depois do 1º quadro da HOME. */
    fun fase(noQuadro: Boolean, depoisDoQuadro: Boolean): String =
        (if (depoisDoQuadro) "[depois " else "[") + (if (noQuadro) "quadro]" else "fila]")

    private val PREFIXOS_SISTEMA = listOf("android.", "java.", "javax.", "kotlin.", "kotlinx.", "dalvik.", "libcore.",
        "sun.", "com.android.", "androidx.", "org.json.")

    private fun doSistema(classe: String) = PREFIXOS_SISTEMA.any { classe.startsWith(it) }

    /**
     * Puro (StartupTraceTest): a pilha (do topo para a base) vira duas chaves: "folha" (as 2 chamadas do topo) e "nosso"
     * (o 1º código fora do sistema e a chamada do sistema logo acima dele, isto é, o que o nosso código pediu).
     */
    fun chavesDaPilha(pilha: List<Pair<String, String>>, fase: String): List<String> {
        fun curto(f: Pair<String, String>) = f.first.substringAfterLast('.') + "." + f.second
        val folha = "$fase folha " + pilha.take(2).joinToString(" < ") { curto(it) }
        val i = pilha.indexOfFirst { !doSistema(it.first) }
        if (i < 0) return listOf(folha)
        val pediu = if (i > 0) curto(pilha[i - 1]) + " < " else ""
        return listOf(folha, "$fase nosso $pediu${pilha[i].first}.${pilha[i].second}")
    }

    /** O nome ofuscado (R8) de uma classe nossa ganha a 1ª classe do sistema de que ela herda: "a.b(TextView)". */
    private fun comPai(chave: String): String = Regex("([\\w.$]+)\\.([\\w$<>-]+)$").find(chave)?.let { m ->
        val classe = m.groupValues[1]
        if (doSistema(classe)) return chave
        val pai = runCatching {
            var k: Class<*>? = Class.forName(classe, false, StartupTrace::class.java.classLoader)
            while (k != null && !doSistema(k.name)) k = k.superclass
            k?.simpleName
        }.getOrNull()
        if (pai == null || pai == "Object") chave else chave.substring(0, m.range.first) + "$classe($pai).${m.groupValues[2]}"
    } ?: chave

    private fun textoAmostras(): String {
        val copia = synchronized(amostras) { amostras.toList() }
        if (copia.isEmpty()) return ""
        return "\n-- amostras da thread principal (a cada ${AMOSTRA_MS} ms; n × ${AMOSTRA_MS} ≈ ms)\n" +
            copia.sortedByDescending { it.second }.take(60).joinToString("\n") { (k, n) -> "%5d  %s".format(n, comPai(k)) }
    }

    /**
     * Abertura a frio, parte 2 (04/12/2026): entre o fim do onCreate do app e o da HOME havia 1,9 s sem etapa. Esta vigia
     * anota cada mensagem da fila principal que leva [FILA_LENTA_MS] ou mais (quem é e quanto levou), até o 1º quadro da
     * HOME (depois dele, até [FILA_TETO_MS], só as de [DEPOIS_LENTA_MS] ou mais, em [textoDepois] e no logcat). Assim o relatório diz se o buraco é trabalho nosso na fila (serviço de acessibilidade,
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
                val t = agora()
                if (!fechada) { if (dur >= FILA_LENTA_MS) marcar("fila ${resumoMensagem(linha)} ${dur}ms") }
                else if (dur >= DEPOIS_LENTA_MS) {
                    val nome = "fila ${resumoMensagem(linha)} ${dur}ms"
                    synchronized(depois) { if (depois.size < MAX) depois += nome to t }
                    Log.i(TAG, "depois do 1º quadro: $nome, terminou em +$t ms do processo")
                }
                if (t > FILA_TETO_MS) pararFila()
            }
        }
    }

    /** A vigia da abertura a frio ainda usa o gancho do Looper (WakeTrace não liga a dela por cima). */
    fun vigiandoFila(): Boolean = vigiandoFila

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

    // Em ordem de tempo: as fases do 1º quadro chegam depois da mensagem da fila que as contém.
    fun relatorio(): String = texto(synchronized(marcas) { marcas.sortedBy { it.second } }, fechada) +
        textoDepois(synchronized(depois) { depois.toList() }) + textoAmostras()

    /** Puro (StartupTraceTest): as mensagens lentas depois do 1º quadro, com o instante em que cada uma terminou. */
    fun textoDepois(d: List<Pair<String, Long>>): String {
        if (d.isEmpty()) return ""
        return "\n-- depois do 1º quadro (mensagens de ${DEPOIS_LENTA_MS} ms ou mais, até ${FILA_TETO_MS / 1000} s do processo)\n" +
            d.joinToString("\n") { (n, t) -> "%-40s termina %6d ms".format(n, t) }
    }

    /** Puro (StartupTraceTest): cada etapa com o instante e quanto levou desde a anterior. */
    fun texto(m: List<Pair<String, Long>>, completa: Boolean): String {
        if (m.isEmpty()) return "sem etapas (o processo não abriu a HOME a frio)"
        val linhas = m.mapIndexed { i, (n, t) -> "%-24s %6d ms  (+%d)".format(n, t, t - (if (i == 0) 0L else m[i - 1].second)) }
        return (if (completa) "" else "abertura ainda sem o 1º quadro da HOME\n") + linhas.joinToString("\n")
    }
}
