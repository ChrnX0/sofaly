package br.paulo.tvlauncher.player

/**
 * Pastas grandes dos servidores de mídia da casa (Jellyfin/Emby e Plex) lidas em páginas (caça r27, 03/12/2026).
 *
 * Porquê: a biblioteca vinha num pedido só. No Jellyfin, uma de 1-2 mil filmes passava do teto de 8 MB da resposta e
 * a pasta inteira dava erro; no Plex, o pedido parava em 5 mil itens (o resto nunca aparecia) e a resposta também
 * batia no teto. Como: páginas de [PAGE] itens até o total que o servidor diz (ou até uma página vir incompleta), com
 * teto de [MAX_ITEMS] na memória. Servidor que ignora o início da página (manda sempre a mesma) para na 1ª repetida.
 *
 * Só lógica pura (sem Android), testada em MediaPagingTest.
 */
object MediaPaging {
    const val PAGE = 300
    const val MAX_ITEMS = 10_000

    /** Uma página: [items] já lidos, [received] quantos o servidor mandou (lidos ou não) e [total] o total, se disse. */
    class Page<T>(val items: List<T>, val received: Int, val total: Int?)

    /** O início da próxima página, ou null quando acabou. [fresh] = itens desta página que não tinham vindo antes. */
    fun next(start: Int, received: Int, total: Int?, fresh: Int, anyItem: Boolean): Int? {
        if (received <= 0) return null
        if (anyItem && fresh == 0) return null   // a mesma página de novo: o servidor não pagina
        val end = start + received
        if (end >= MAX_ITEMS) return null
        return if (total != null && total > 0) end.takeIf { it < total } else end.takeIf { received >= PAGE }
    }

    /** Lê as páginas ([fetch] recebe o início) e junta tudo sem repetir ([key]), na ordem do servidor. */
    fun <T> collect(key: (T) -> String, fetch: (Int) -> Page<T>): List<T> {
        val out = ArrayList<T>()
        val seen = HashSet<String>()
        var start = 0
        while (true) {
            val p = fetch(start)
            var fresh = 0
            for (item in p.items) {
                if (!seen.add(key(item))) continue
                out += item; fresh++
                if (out.size >= MAX_ITEMS) return out
            }
            start = next(start, p.received, p.total, fresh, p.items.isNotEmpty()) ?: return out
        }
    }
}
