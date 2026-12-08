package br.paulo.tvlauncher.player

/**
 * Cartão "Para ver" da HOME (issue #1583, 08/12/2026). Porquê: marcar um filme/série como interesse (OK segurado 2 s,
 * ou vindo do Trakt/Simkl) já é a lista de "quero ver depois", mas ela só aparecia dentro de Filmes/Séries. Para quê:
 * a HOME mostra o último marcado e quantos esperam, e um OK leva direto à lista. Como: só lógica pura sobre as listas
 * que o PlayerArmazem já guarda por perfil (interesses) e o catálogo em cache; a HOME chama [escolher] fora da tela.
 * Teste: ParaVerTest.
 */
object ParaVer {
    /** Extra da Intent de Filmes/Séries: abre já na categoria Interesses (a mesma lista que o OK segurado monta). */
    const val EXTRA_INTERESSES = "br.paulo.tvlauncher.extra.PARA_VER"

    /** [total] = quantos esperam (filmes + séries); [titulo] = o último marcado; [serie] = qual tela abrir. */
    data class Resumo(val total: Int, val titulo: String, val serie: Boolean)

    /**
     * O último marcado ainda não começado. Os interesses vêm na ordem em que entraram (o último é o mais novo); como
     * filmes e séries ficam em arquivos separados, sem data comum, o título é o último filme e, sem filme, a última
     * série. Interesse que saiu do catálogo (lista trocada) e filme já começado não contam. Nada sobrando = null.
     */
    fun escolher(
        filmes: Collection<Filme>, series: Collection<Serie>,
        interessesFilmes: Collection<String>, interessesSeries: Collection<String>,
        filmesIniciados: Set<String> = emptySet(),
    ): Resumo? {
        val porFilme = filmes.associateBy { it.chave }
        val porSerie = series.associateBy { it.chave }
        val f = interessesFilmes.mapNotNull { porFilme[it] }.filter { it.chave !in filmesIniciados }
        val s = interessesSeries.mapNotNull { porSerie[it] }
        val total = f.size + s.size
        if (total == 0) return null
        return f.lastOrNull()?.let { Resumo(total, it.nome, serie = false) }
            ?: Resumo(total, s.last().nome, serie = true)
    }
}
