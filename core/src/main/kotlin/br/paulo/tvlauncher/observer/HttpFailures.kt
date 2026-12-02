package br.paulo.tvlauncher.observer

/**
 * Um serviço que falha de novo e de novo enquanto a internet funciona (lição do cliente HTTP único da G, #1003): o
 * [br.paulo.tvlauncher.Http.call] conta aqui cada pedido. [STREAK] falhas seguidas do mesmo site, com outro site
 * respondendo depois que a sequência começou, viram uma lição no autoexame ([SofyLessonsTv.scanStores]).
 *
 * Guarda só o domínio curto ("met.no"; "provedor.com.br" sob um sufixo de dois níveis); endereço da casa (IP, .local, .lan,
 * nome sem ponto) vira "lan". Nunca a URL. Pura e na memória do processo.
 */
object HttpFailures {
    const val STREAK = 5
    private class Streak(var n: Int = 0, var since: Long = 0L, var flagged: Boolean = false)
    private val streaks = HashMap<String, Streak>()
    private val okAt = HashMap<String, Long>()
    private val found = HashMap<String, Int>()

    /**
     * Segundo nível dos sufixos públicos de dois níveis sob um país de 2 letras ("com.br", "co.uk", "com.au", "ne.jp"...).
     * Sem isto todo site ".com.br" virava a mesma chave "com.br": o sucesso de um apagava a sequência de outro que estava
     * caindo, e a lição dizia só "com.br" (caça 02/12/2026).
     */
    private val SLD = setOf("com", "net", "org", "gov", "edu", "mil", "co", "ac", "or", "ne", "go", "gob", "nic", "art", "blog", "eco", "tv", "app", "dev", "srv")

    /** "api.met.no" -> "met.no"; "painel.provedor.com.br" -> "provedor.com.br"; "192.168.0.5", "tv.local", "nas" -> "lan". Pura. */
    fun key(host: String?): String {
        val h = host.orEmpty().lowercase().trimEnd('.')
        if (h.isEmpty() || '.' !in h || ':' in h || h.all { it.isDigit() || it == '.' }) return LAN
        if (h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home") || h.endsWith(".internal")) return LAN
        val p = h.split('.')
        val n = if (p.size >= 3 && p.last().length == 2 && p[p.size - 2] in SLD) 3 else 2
        return p.takeLast(n).joinToString(".")
    }

    /** A chave que não prova internet viva: um aparelho da casa (Home Assistant, Plex, o roteador) responde sem internet. */
    const val LAN = "lan"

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
        // Só conta com a internet viva: outro site DA INTERNET respondeu depois que esta sequência começou. Um aparelho da
        // casa respondendo não prova nada (caça 02/12/2026: internet caída com o Home Assistant da LAN no ar acusava o met.no).
        if (okAt.any { (outro, em) -> outro != k && outro != LAN && em >= s.since }) { s.flagged = true; found[k] = s.n }
    }

    /** Devolve os sites que entraram em falha repetida desde a última leitura e zera. */
    @Synchronized fun drain(): Map<String, Int> = HashMap(found).also { found.clear() }

    /** Só para testes: outros testes do mesmo processo chamam Http.call de verdade e deixam rastro aqui. */
    @Synchronized fun reset() { streaks.clear(); okAt.clear(); found.clear() }
}
