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

    /**
     * O site de um endereço (minúsculo, sem "www."), ou null se não for http/https com site. Lê o endereço como o
     * Chromium: a barra invertida também fecha o site e vale o ÚLTIMO "@" (revisão 02/12/2026: "evil.com\.youtube.com"
     * passava como youtube.com e abria evil.com). Site com qualquer letra fora de a-z, 0-9, "." e "-" (acento, "%",
     * espaço) vira null, o lado seguro: o site de verdade chega em punycode e passa.
     */
    fun host(url: String): String? {
        val u = url.trim()
        if (!BrowserRules.allowed(u)) return null
        val depois = u.substringAfter("://", "")
        val fim = depois.indexOfFirst { it == '/' || it == '\\' || it == '?' || it == '#' }
        val autoridade = if (fim < 0) depois else depois.substring(0, fim)
        val semUsuario = autoridade.substringAfterLast('@')
        val h = (if (semUsuario.startsWith("[")) "" else semUsuario.substringBefore(':')).lowercase().trimEnd('.').removePrefix("www.")
        return h.takeIf { it.isNotEmpty() && '.' in it && SITE.matches(it) }
    }

    private val SITE = Regex("[a-z0-9-]+(\\.[a-z0-9-]+)+")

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
