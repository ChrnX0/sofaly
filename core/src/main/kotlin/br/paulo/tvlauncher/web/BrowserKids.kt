package br.paulo.tvlauncher.web

import org.json.JSONArray

/**
 * Sites liberados no modo infantil do navegador (item 2 da fila do navegador, 02/12/2026).
 *
 * Porquê: com o modo infantil ligado, TV ao vivo, Filmes e Séries já só mostram o que os pais liberaram; um navegador
 * aberto na internet inteira furaria essa regra. Para quê: no modo infantil só abrem os sites da lista dos pais; qualquer
 * outro mostra "site não liberado" e só os pais, com o PIN, liberam na hora. Como: a lista guarda só o site (sem "www.");
 * liberar "exemplo.com" vale também para "api.exemplo.com" mas nunca para "exemplo.com.golpe.net" nem "meuexemplo.com".
 * Lógica pura, sem Android, testada em BrowserKidsTest. Quem decide se o modo infantil está ligado é o ControleParental.
 */
object BrowserKids {
    const val MAX = 100

    /** O site de um endereço (minúsculo, sem "www."), ou null se não for http/https com site. */
    fun host(url: String): String? {
        val u = url.trim()
        if (!BrowserRules.allowed(u)) return null
        val h = BrowserRules.siteName(u).lowercase().trimEnd('.')
        return h.takeIf { it.isNotEmpty() && '.' in it && it != u.lowercase() }
    }

    /** O endereço está liberado? Vale o site igual ou um subdomínio dele. */
    fun allows(sites: Set<String>, url: String): Boolean {
        val h = host(url) ?: return false
        return sites.any { h == it || h.endsWith(".$it") }
    }

    /** Libera o site do endereço (sem repetir, no máximo [MAX]); endereço sem site válido não muda nada. */
    fun add(sites: Set<String>, url: String): Set<String> {
        val h = host(url) ?: return sites
        return if (h in sites || sites.size >= MAX) sites else sites + h
    }

    fun remove(sites: Set<String>, site: String): Set<String> = sites - site.lowercase().removePrefix("www.")

    fun toJson(sites: Set<String>): String = JSONArray(sites.sorted()).toString()

    /** Texto estragado ou vazio vira lista vazia (tudo bloqueado, o lado seguro). */
    fun parse(json: String?): Set<String> {
        if (json.isNullOrBlank()) return emptySet()
        return runCatching {
            val a = JSONArray(json)
            (0 until a.length()).map { a.optString(it).lowercase().removePrefix("www.").trim() }.filter { it.isNotEmpty() && '.' in it }.take(MAX).toSet()
        }.getOrDefault(emptySet())
    }
}
