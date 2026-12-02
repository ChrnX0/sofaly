package br.paulo.tvlauncher.observer

/**
 * Um serviço que falha de novo e de novo enquanto a internet funciona (lição do cliente HTTP único da G, #1003): o
 * [br.paulo.tvlauncher.Http.call] conta aqui cada pedido. [STREAK] falhas seguidas do mesmo site, com outro site
 * respondendo depois que a sequência começou, viram uma lição no autoexame ([SofyLessonsTv.scanStores]).
 *
 * Guarda só o domínio curto ("met.no"); endereço da casa (IP, .local, .lan, nome sem ponto) vira "lan". Nunca a URL.
 * Pura e na memória do processo.
 */
object HttpFailures {
    const val STREAK = 5
    private class Streak(var n: Int = 0, var since: Long = 0L, var flagged: Boolean = false)
    private val streaks = HashMap<String, Streak>()
    private val okAt = HashMap<String, Long>()
    private val found = HashMap<String, Int>()

    /** "api.met.no" -> "met.no"; "192.168.0.5", "tv.local", "nas" -> "lan". Pura. */
    fun key(host: String?): String {
        val h = host.orEmpty().lowercase().trimEnd('.')
        if (h.isEmpty() || '.' !in h || ':' in h || h.all { it.isDigit() || it == '.' }) return "lan"
        if (h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home") || h.endsWith(".internal")) return "lan"
        return h.split('.').takeLast(2).joinToString(".")
    }

    @Synchronized fun ok(host: String?, now: Long = System.currentTimeMillis()) {
        val k = key(host)
        okAt[k] = now
        streaks.remove(k)
    }

    @Synchronized fun failed(host: String?, now: Long = System.currentTimeMillis()) {
        val k = key(host)
        val s = streaks.getOrPut(k) { Streak(since = now) }
        s.n++
        if (s.flagged || s.n < STREAK) return
        // Só conta com a internet viva: outro site respondeu depois que esta sequência começou.
        if (okAt.any { (outro, em) -> outro != k && em >= s.since }) { s.flagged = true; found[k] = s.n }
    }

    /** Devolve os sites que entraram em falha repetida desde a última leitura e zera. */
    @Synchronized fun drain(): Map<String, Int> = HashMap(found).also { found.clear() }

    /** Só para testes: outros testes do mesmo processo chamam Http.call de verdade e deixam rastro aqui. */
    @Synchronized fun reset() { streaks.clear(); okAt.clear(); found.clear() }
}
