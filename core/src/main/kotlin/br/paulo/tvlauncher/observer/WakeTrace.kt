package br.paulo.tvlauncher.observer

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.family.Diario
import java.io.File

/**
 * O que pesa na thread da tela quando a TV acorda (11/12/2026). Quem liga a TV não passa pela abertura a frio (o processo
 * segue vivo no sono): passa pelo onResume da HOME depois do SCREEN_ON. Num acordar real depois de ~10 min dormindo o
 * logcat mostrou "desenhar=416 ms" no preencherApps, sem dizer o quê. Esta vigia liga no SCREEN_ON e, por [JANELA_MS],
 * anota cada mensagem da fila principal de [LENTA_MS] ou mais (quem é, quando começou e quanto levou, contando do
 * SCREEN_ON), quanto a thread ficou ocupada no total e quando saiu o 1º quadro da HOME. Guarda os [GUARDADAS] últimos
 * acordares na memória do processo. adb: `EXTRAS --es o acordar`; logcat: tag [TAG].
 *
 * Com o arquivo [FLAG_AMOSTRAR] (`EXTRAS --es o acordar_amostrar --ez ligar true`) também fotografa a pilha da thread
 * principal a cada [AMOSTRA_MS] na janela (o mesmo formato da abertura a frio). As fotos pausam a thread um instante:
 * compare só acordares com ela desligada.
 */
object WakeTrace {
    private const val TAG = "TvLauncher.Acordar"
    const val JANELA_MS = 5_000L
    const val LENTA_MS = 30L
    private const val MAX_LENTAS = 40
    private const val GUARDADAS = 5
    const val FLAG_AMOSTRAR = "amostrar_acordar"
    private const val AMOSTRA_MS = 4L

    /**
     * Teto do acordar (15/12/2026). Na v496124 a tela ficou ocupada 1525 ms com travadas de 112-205 ms na saída da logo;
     * da v501109 em diante, 576-682 ms e nenhuma mensagem acima de 54 ms, sem que se saiba qual commit trouxe o ganho.
     * Sem teste de JVM que meça isso, quem vigia é o próprio app: passou de um destes, anota no diário da TV.
     */
    const val TETO_OCUPADA_MS = 1_000L
    const val TETO_MENSAGEM_MS = 100L
    private const val AVISO_INTERVALO_MS = 6 * 60 * 60_000L
    @Volatile private var ultimoAviso = 0L

    /** Um acordar: mensagens lentas (nome, início e duração em ms desde o SCREEN_ON), ocupação total e o 1º quadro. */
    data class Acordar(
        val lentas: List<Triple<String, Long, Long>>,
        val ocupadaMs: Long,
        val mensagens: Int,
        val quadroMs: Long?,
        val amostras: List<Pair<String, Int>> = emptyList(),
        val marcas: List<Pair<String, Long>> = emptyList(),
        val custos: List<Triple<String, Long, Long>> = emptyList(),
    )

    private val guardadas = ArrayDeque<Acordar>()
    @Volatile private var atual: Janela? = null
    @Volatile private var zeroAtual = 0L

    /** A janela em curso. Pura (WakeTraceTest): recebe cada mensagem já medida e diz quando fechar. */
    class Janela(private val lentaMs: Long = LENTA_MS, private val janelaMs: Long = JANELA_MS) {
        val lentas = ArrayList<Triple<String, Long, Long>>()
        var ocupada = 0L; private set
        var mensagens = 0; private set
        @Volatile var quadro: Long? = null
        val marcas = ArrayList<Pair<String, Long>>()   // momentos com nome (a logo esmaece, a logo saiu), só na thread da tela
        /** Leituras cronometradas de qualquer thread (nome, início e duração em ms desde o SCREEN_ON); sincronizada. */
        val custos = ArrayList<Triple<String, Long, Long>>()

        fun custo(nome: String, inicio: Long, dur: Long) {
            if (inicio < janelaMs) synchronized(custos) { if (custos.size < MAX_LENTAS) custos += Triple(nome, inicio, dur) }
        }

        /** [inicio] em ms desde o SCREEN_ON. Devolve true quando a janela acabou (a mensagem já conta). */
        fun mensagem(nome: () -> String, inicio: Long, dur: Long): Boolean {
            if (inicio < janelaMs) {
                mensagens++
                ocupada += dur
                if (dur >= lentaMs && lentas.size < MAX_LENTAS) lentas += Triple(nome(), inicio, dur)
            }
            return inicio + dur >= janelaMs
        }

        fun fechar(amostras: List<Pair<String, Int>> = emptyList()) =
            Acordar(lentas.toList(), ocupada, mensagens, quadro, amostras, marcas.toList(), synchronized(custos) { custos.toList() })
    }

    /**
     * Chamado no SCREEN_ON (thread da tela). Não liga se a vigia da abertura a frio ainda está na fila (ela usa o mesmo
     * gancho do Looper) nem se outra janela está aberta.
     */
    fun acendeu(c: Context) {
        if (atual != null || StartupTrace.vigiandoFila()) return
        val zero = SystemClock.uptimeMillis()
        val j = Janela()
        zeroAtual = zero
        atual = j
        for (p in ColdOpenDefer.desligadas()) j.marcas += "ab_${p}_desligado" to 0L   // em que lado do A/B este acordar estava
        val amostras = HashMap<String, Int>()
        var inicio = 0L
        var linha = ""
        Looper.getMainLooper().setMessageLogging { s ->
            if (s.startsWith(">>>>>")) { inicio = SystemClock.uptimeMillis(); linha = s }
            else if (s.startsWith("<<<<<")) {
                val fim = SystemClock.uptimeMillis()
                val l = linha
                if (j.mensagem({ StartupTrace.resumoMensagem(l) }, inicio - zero, fim - inicio)) fechar(j, amostras)
            }
        }
        amostrar(c.applicationContext, zero, amostras)
    }

    /** Um momento com [nome] na janela em curso (thread da tela), em ms desde o SCREEN_ON. Fora de um acordar: nada. */
    fun marcar(nome: String) {
        val j = atual ?: return
        j.marcas += nome to (SystemClock.uptimeMillis() - zeroAtual)
    }

    /**
     * Quanto custou uma leitura que roda na volta à HOME ([nome], de qualquer thread), se cair num acordar (15/12/2026):
     * os cartões dos apps (#2118) e as contas do "Quem está vendo?" (#2117) saíram de antes do 1º quadro, mas a leitura em
     * si continua; a fila principal não a vê quando roda em fundo. [inicioUptime] = SystemClock.uptimeMillis() antes dela.
     */
    fun custo(nome: String, inicioUptime: Long) {
        val j = atual ?: return
        j.custo(nome, inicioUptime - zeroAtual, SystemClock.uptimeMillis() - inicioUptime)
    }

    /** O 1º quadro da HOME depois do SCREEN_ON, em ms desde ele (CompatibilidadeTv.quadroDaHome). */
    fun quadro(ms: Long) { atual?.let { if (it.quadro == null) it.quadro = ms } }

    private fun fechar(j: Janela, amostras: HashMap<String, Int>) {
        if (atual !== j) return
        Looper.getMainLooper().setMessageLogging(null)
        atual = null
        val a = j.fechar(synchronized(amostras) { amostras.toList() }.sortedByDescending { it.second }.take(40))
        synchronized(guardadas) { guardadas.addFirst(a); while (guardadas.size > GUARDADAS) guardadas.removeLast() }
        Log.i(TAG, resumo(a))
        val motivo = travou(a) ?: return
        Log.w(TAG, "acordar travado: $motivo")
        val agora = SystemClock.elapsedRealtime()
        if (ultimoAviso != 0L && ClockAge.elapsed(ultimoAviso, agora) < AVISO_INTERVALO_MS) return
        ultimoAviso = agora
        val app = runCatching { AppContext.app }.getOrNull() ?: return
        Fundo.rodar("acordar-aviso") { runCatching { Diario.anotar(app, "tv", "Acordar travado", motivo) } }
    }

    /**
     * Puro (WakeTraceTest): por que este acordar passou do teto, ou null. Com as fotos da pilha ligadas não avisa
     * (elas pausam a thread e inflam os tempos).
     */
    fun travou(a: Acordar): String? {
        if (a.amostras.isNotEmpty()) return null
        val pior = a.lentas.maxByOrNull { it.third }
        val partes = ArrayList<String>()
        if (a.ocupadaMs > TETO_OCUPADA_MS) partes += "tela ocupada ${a.ocupadaMs} ms (teto $TETO_OCUPADA_MS)"
        if (pior != null && pior.third >= TETO_MENSAGEM_MS) partes += "${pior.first} ${pior.third} ms@${pior.second} (teto $TETO_MENSAGEM_MS)"
        return partes.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    private fun amostrar(c: Context, zero: Long, amostras: HashMap<String, Int>) {
        val principal = Looper.getMainLooper().thread
        Thread({
            // O arquivo é conferido aqui, fora da thread da tela.
            if (!File(c.filesDir, FLAG_AMOSTRAR).exists()) return@Thread
            while (SystemClock.uptimeMillis() - zero < JANELA_MS && atual != null) {
                val chaves = StartupTrace.chavesDaPilha(principal.stackTrace.map { it.className to it.methodName }, "[acordar]")
                synchronized(amostras) { for (k in chaves) amostras[k] = (amostras[k] ?: 0) + 1 }
                try { Thread.sleep(AMOSTRA_MS) } catch (_: InterruptedException) { break }
            }
        }, "amostra-acordar").apply { isDaemon = true; priority = Thread.MAX_PRIORITY }.start()
    }

    /** Puro (WakeTraceTest): uma linha para o logcat. */
    fun resumo(a: Acordar): String =
        "quadro=${a.quadroMs?.let { "$it ms" } ?: "-"} ocupada=${a.ocupadaMs} ms em ${a.mensagens} mensagens; lentas: " +
            a.lentas.joinToString(", ") { (n, t, d) -> "$n ${d}ms@$t" }.ifEmpty { "nenhuma" }

    /** Puro (WakeTraceTest): o relatório de um acordar, mensagens lentas em ordem de tempo. */
    fun texto(a: Acordar): String {
        val sb = StringBuilder()
        sb.append("1º quadro da HOME: ").append(a.quadroMs?.let { "$it ms" } ?: "fora da janela")
            .append(" | thread da tela ocupada ${a.ocupadaMs} ms em ${a.mensagens} mensagens (janela ${JANELA_MS / 1000} s)\n")
        if (a.marcas.isNotEmpty()) sb.append("marcas: ").append(a.marcas.joinToString(", ") { (n, t) -> "$n ${t} ms" }).append('\n')
        if (a.custos.isNotEmpty()) sb.append("custos: ").append(a.custos.joinToString(", ") { (n, t, d) -> "$n ${d} ms@$t" }).append('\n')
        if (a.lentas.isEmpty()) sb.append("nenhuma mensagem de $LENTA_MS ms ou mais\n")
        for ((n, t, d) in a.lentas.sortedBy { it.second }) sb.append("%-44s começa %5d ms  leva %4d ms\n".format(n, t, d))
        if (a.amostras.isNotEmpty()) {
            sb.append("-- amostras (a cada $AMOSTRA_MS ms; n × $AMOSTRA_MS ≈ ms)\n")
            a.amostras.forEach { (k, n) -> sb.append("%5d  %s\n".format(n, k)) }
        }
        return sb.toString().trimEnd()
    }

    fun relatorio(): String {
        val lista = synchronized(guardadas) { guardadas.toList() }
        if (lista.isEmpty()) return if (atual != null) "acordar em curso; ver de novo em ${JANELA_MS / 1000} s" else
            "nenhum acordar medido desde que o processo subiu"
        return lista.mapIndexed { i, a -> "== acordar ${i + 1} (mais recente primeiro)\n" + texto(a) }.joinToString("\n\n")
    }
}
