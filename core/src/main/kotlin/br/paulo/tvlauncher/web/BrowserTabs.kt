package br.paulo.tvlauncher.web

import org.json.JSONArray
import org.json.JSONObject

/**
 * Abas do navegador (02/12/2026). Porquê: ler uma notícia e abrir o vídeo dela, ou comparar dois sites, obriga a perder a
 * página de antes; BrowseHere e TV Bro têm abas. Para quê: ter até [MAX] páginas abertas e voltar a cada uma onde parou.
 * Como: só UMA página fica viva no WebView (a TV de 32 bits gasta 170 a 290 MB por página, medido na Sala); as outras
 * guardam o endereço, o título e o estado do histórico, e a tela as recarrega ao trocar. Aqui fica só a lista (lógica
 * pura, sem Android, com teste); quem guarda o estado do WebView é a BrowserActivity. Nada vai para o disco: as abas
 * acabam quando a tela fecha, como o processo do navegador.
 */
object BrowserTabs {
    const val MAX = 6

    data class Tab(val id: Int, val url: String, val title: String)

    /** [activeId] é sempre o id de uma aba de [tabs]; [nextId] só cresce, então um id fechado nunca volta. */
    data class State(val tabs: List<Tab>, val activeId: Int, val nextId: Int) {
        val active: Tab get() = tabs.first { it.id == activeId }
    }

    fun start(url: String): State = State(listOf(Tab(1, url, BrowserRules.siteName(url))), 1, 2)

    /** Nova aba, que vira a ativa. Com [MAX] abertas, devolve null (a tela avisa) em vez de apagar uma. */
    fun open(s: State, url: String): State? {
        if (s.tabs.size >= MAX) return null
        val t = Tab(s.nextId, url, BrowserRules.siteName(url))
        return State(s.tabs + t, t.id, s.nextId + 1)
    }

    /** A aba ativa mudou de página: guarda o endereço e o título (título vazio fica com o nome do site). */
    fun update(s: State, url: String, title: String): State {
        if (!BrowserRules.allowed(url)) return s
        val nome = title.trim().ifEmpty { BrowserRules.siteName(url) }
        return s.copy(tabs = s.tabs.map { if (it.id == s.activeId) it.copy(url = url, title = nome) else it })
    }

    /** Troca a ativa; id que não existe não muda nada. */
    fun select(s: State, id: Int): State = if (s.tabs.any { it.id == id }) s.copy(activeId = id) else s

    /**
     * As abas em texto, para o Android guardar quando recria a tela (revisão 02/12/2026, achado F4: o processo :browser
     * morria por falta de memória com o vídeo no player e, na volta, todas as abas sumiam). Só endereço e título; o
     * histórico de cada uma vai à parte, no Bundle do WebView.
     */
    fun toJson(s: State): String = JSONObject()
        .put("active", s.activeId).put("next", s.nextId)
        .put("tabs", JSONArray().apply { s.tabs.forEach { put(JSONObject().put("id", it.id).put("url", it.url).put("title", it.title)) } })
        .toString()

    /**
     * Volta do texto de [toJson]. Texto estragado, sem abas, com endereço que não é http/https, ids repetidos ou ativa que
     * não existe = null (a tela começa do zero, como antes). Mais de [MAX] abas fica nas primeiras [MAX].
     */
    fun fromJson(json: String?): State? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val o = JSONObject(json)
            val a = o.getJSONArray("tabs")
            val tabs = (0 until minOf(a.length(), MAX)).map {
                val t = a.getJSONObject(it)
                val url = t.getString("url")
                val titulo = (if (t.isNull("title")) "" else t.optString("title").trim()).ifEmpty { BrowserRules.siteName(url) }
                Tab(t.getInt("id"), url, titulo)
            }
            if (tabs.isEmpty() || tabs.any { it.id <= 0 || it.id == Int.MAX_VALUE || !BrowserRules.allowed(it.url) }) return null
            if (tabs.map { it.id }.toSet().size != tabs.size) return null
            val ativa = o.getInt("active")
            if (tabs.none { it.id == ativa }) return null
            val proximo = maxOf(o.optInt("next", 0), tabs.maxOf { it.id } + 1)
            State(tabs, ativa, proximo)
        }.getOrNull()
    }

    /**
     * Fecha uma aba. A última não fecha (o navegador sempre tem uma página). Fechando a ativa, a vizinha da direita
     * assume; se era a última da fila, a da esquerda.
     */
    fun close(s: State, id: Int): State {
        val i = s.tabs.indexOfFirst { it.id == id }
        if (i < 0 || s.tabs.size == 1) return s
        val resto = s.tabs.filterIndexed { j, _ -> j != i }
        val ativa = if (id != s.activeId) s.activeId else resto[minOf(i, resto.size - 1)].id
        return s.copy(tabs = resto, activeId = ativa)
    }
}
