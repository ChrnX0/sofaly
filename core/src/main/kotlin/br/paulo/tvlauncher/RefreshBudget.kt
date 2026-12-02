package br.paulo.tvlauncher

/**
 * Quanto tempo uma leitura da árvore de acessibilidade pode gastar relendo nós no app (caça 02/12/2026, revisão da
 * TvAccessibility.fresh). Abaixo da API 33 cada nó relido é uma ida síncrona ao app; num app travado cada uma pode levar
 * 5 s até desistir, e com 600 a 800 nós a leitura levaria minutos. Passado o [limitMs] (contado da criação), [allows]
 * passa a dizer false: quem lê fica com o que o cache já tem. [onExhausted] é chamado uma vez só, com o tempo gasto.
 *
 * Lógica pura: o relógio vem de fora ([clock], em ms) para o teste. Um orçamento por leitura; não é seguro entre threads.
 */
class RefreshBudget(
    val limitMs: Long = DEFAULT_MS,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val onExhausted: (spentMs: Long) -> Unit = {},
) {
    private val start = clock()

    /** true depois que o tempo acabou (fica true). */
    var exhausted = false
        private set

    /** Ainda dá para reler um nó? A 1ª vez que diz false avisa [onExhausted]. */
    fun allows(): Boolean {
        if (exhausted) return false
        val spent = clock() - start
        if (spent < limitMs) return true
        exhausted = true
        onExhausted(spent)
        return false
    }

    companion object {
        /** 3 s: uma árvore normal (até umas centenas de nós) relê bem abaixo disso; só um app travado chega lá. */
        const val DEFAULT_MS = 3_000L
    }
}
