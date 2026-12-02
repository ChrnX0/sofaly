package br.paulo.tvlauncher.web

/**
 * Sugestões enquanto se digita o endereço (02/12/2026).
 *
 * Porquê: com o controle remoto cada letra custa; o site que a casa já abriu (favorito ou histórico) não precisa ser
 * digitado inteiro. Para quê: ao escrever "g1" ou "wiki" aparecem até 5 páginas do perfil e um OK abre a certa.
 * Como: favoritos primeiro, depois o histórico (mais novo primeiro); acha pelo começo do site, depois por qualquer parte
 * do site ou do título; sem repetir a mesma página ([BrowserFavorites.key]). Com menos de 2 letras, ou com o que já
 * parece um endereço completo (esquema ou barra), não sugere nada. Lógica pura, sem Android, com teste.
 */
object BrowserSuggest {
    const val MAX = 5
    const val MIN_LETRAS = 2

    data class Sugestao(val url: String, val title: String)

    fun sugerir(consulta: String, favoritos: List<BrowserFavorites.Fav>, historico: List<BrowserHistory.Item>): List<Sugestao> {
        val q = consulta.trim().lowercase()
        if (q.length < MIN_LETRAS || q.contains("://") || q.contains(' ')) return emptyList()
        val todas = favoritos.map { Sugestao(it.url, it.title) } + historico.map { Sugestao(it.url, it.title) }
        val vistos = HashSet<String>()
        val unicas = todas.filter { BrowserRules.allowed(it.url) && vistos.add(BrowserFavorites.key(it.url)) }
        fun posicao(s: Sugestao): Int {
            val site = BrowserZoom.site(s.url)
            return when {
                site.startsWith(q) -> 0
                site.contains(q) -> 1
                s.title.lowercase().contains(q) -> 2
                else -> -1
            }
        }
        // sortedBy é estável: dentro do mesmo grau, favoritos antes e depois o histórico mais novo.
        return unicas.map { it to posicao(it) }.filter { it.second >= 0 }.sortedBy { it.second }.map { it.first }.take(MAX)
    }
}
