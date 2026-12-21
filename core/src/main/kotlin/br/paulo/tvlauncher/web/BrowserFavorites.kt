package br.paulo.tvlauncher.web

import org.json.JSONArray
import org.json.JSONObject

/**
 * Favoritos do navegador (cleanyourtv, item 7). Porquê: quem usa a TV não digita endereço com o controle; o site que a
 * casa abre toda semana (notícia, TV pública, banco) precisa estar a um OK de distância. Para quê: a lista é de cada
 * perfil (quem guarda escolhe a chave, ver BrowserActivity). Como: lista curta, mais nova primeiro, sem repetir a mesma
 * página, só endereços http/https; texto em JSON para as preferências. Lógica pura, sem Android, com teste.
 */
object BrowserFavorites {
    const val MAX = 60

    data class Fav(val url: String, val title: String)

    /** Chave para achar "a mesma página": sem #trecho, sem "/" no fim, esquema e site em minúscula. */
    fun key(url: String): String {
        val u = url.trim().substringBefore('#').trimEnd('/')
        val i = u.indexOf("://")
        if (i < 0) return u
        val j = u.indexOf('/', i + 3)
        return if (j < 0) u.lowercase() else u.substring(0, j).lowercase() + u.substring(j)
    }

    fun has(list: List<Fav>, url: String): Boolean = list.any { key(it.url) == key(url) }

    /** Entra no começo; se a página já estava, só sobe e atualiza o título. Endereço que não é http/https é ignorado. */
    fun add(list: List<Fav>, url: String, title: String): List<Fav> {
        val u = url.trim()
        if (!BrowserRules.allowed(u)) return list
        val nome = title.trim().ifEmpty { BrowserRules.siteName(u) }
        return (listOf(Fav(u, nome)) + list.filter { key(it.url) != key(u) }).take(MAX)
    }

    fun remove(list: List<Fav>, url: String): List<Fav> = list.filter { key(it.url) != key(url) }

    fun toJson(list: List<Fav>): String =
        JSONArray().also { a -> list.forEach { a.put(JSONObject().put("u", it.url).put("t", it.title)) } }.toString()

    /** Texto estragado ou vazio vira lista vazia; item sem endereço válido é descartado. */
    fun parse(json: String?): List<Fav> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val u = if (o.isNull("u")) "" else o.optString("u").trim()
                val t = if (o.isNull("t")) "" else o.optString("t").trim()
                if (!BrowserRules.allowed(u)) null else Fav(u, t.ifBlank { BrowserRules.siteName(u) })
            }.take(MAX)
        }.getOrDefault(emptyList())
    }
}
