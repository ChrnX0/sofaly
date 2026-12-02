package br.paulo.tvlauncher.observer

/**
 * Itens que uma lista guardada pulou ao ler (lição da caça, 02/12/2026; #974/#975). Antes, um item estragado ou de tipo
 * desconhecido (backup de versão mais nova) zerava a lista inteira; agora o leitor pula só ele e conta aqui. A Sofy lê
 * a contagem no autoexame ([SofyLessonsTv.scanStores]) e anota a lição: a lista leu, mas perdeu algo.
 *
 * Só o nome da lista e quantos itens; nunca o conteúdo. Pura e na memória do processo (zera a cada início).
 */
object StoreSkips {
    private val counts = HashMap<String, Int>()

    /** O leitor da lista [store] pulou [n] itens. */
    @Synchronized fun skipped(store: String, n: Int = 1) { if (n > 0) counts[store] = (counts[store] ?: 0) + n }

    /** Devolve o que juntou desde a última leitura e zera. */
    @Synchronized fun drain(): Map<String, Int> = HashMap(counts).also { counts.clear() }
}
