package br.paulo.tvlauncher.web

import org.json.JSONArray
import org.json.JSONObject

/**
 * Histórico do navegador por perfil (item 2 da fila do navegador, 02/12/2026).
 *
 * Porquê: com o controle remoto ninguém lembra nem redigita o endereço da página de ontem; e numa casa com perfis, o
 * histórico de um não pode aparecer para o outro. Para quê: "Histórico" no menu de favoritos mostra as últimas páginas
 * do perfil de quem está usando, e cada perfil limpa o seu. Como: lista curta, mais nova primeiro, uma linha por página
 * (a mesma página de novo só sobe), só http/https, sem a versão com #trecho; texto em JSON nas preferências
 * "browser_hist", chave "hist:" + Perfil.chaveDados (a mesma lógica dos favoritos, [BrowserFavorites]). Lógica pura.
 */
object BrowserHistory {
    const val MAX = 100

    data class Item(val url: String, val title: String)

    /** A página entra no começo; se já estava, só sobe e atualiza o título. Endereço que não é http/https é ignorado. */
    fun add(list: List<Item>, url: String, title: String): List<Item> {
        val u = url.trim()
        if (!BrowserRules.allowed(u)) return list
        val nome = title.trim().ifEmpty { BrowserRules.siteName(u) }
        val chave = BrowserFavorites.key(u)
        return (listOf(Item(u, nome)) + list.filter { BrowserFavorites.key(it.url) != chave }).take(MAX)
    }

    fun toJson(list: List<Item>): String =
        JSONArray().also { a -> list.forEach { a.put(JSONObject().put("u", it.url).put("t", it.title)) } }.toString()

    /** Texto estragado ou vazio vira lista vazia; item sem endereço válido é descartado. */
    fun parse(json: String?): List<Item> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val u = if (o.isNull("u")) "" else o.optString("u").trim()
                val t = if (o.isNull("t")) "" else o.optString("t").trim()
                if (!BrowserRules.allowed(u)) null else Item(u, t.ifBlank { BrowserRules.siteName(u) })
            }.take(MAX)
        }.getOrDefault(emptyList())
    }
}
