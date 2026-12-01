package br.paulo.tvlauncher.web

import java.net.URI

/**
 * Achar o vídeo de uma página para o navegador do Sofaly (item 7 da lista do cleanyourtv, 01/12/2026).
 *
 * Porquê: no controle remoto, tocar num vídeo dentro de uma página (WebView) é ruim (cursor, tela pequena, sem
 * legenda nem retomar). Para quê: o navegador entrega o endereço do vídeo ao player do Sofaly, que já sabe tocar
 * http/HLS em tela cheia. Como: o navegador (em :app, depois) passa para cá cada endereço que a página pediu e o
 * HTML dela; esta regra pura diz quais são vídeo e qual vale mais. Só regra (sem Android, sem rede), testada em
 * VideoSnifferTest; nada aqui baixa nem guarda vídeo.
 */
object VideoSniffer {
    enum class Kind { HLS, DASH, MP4, WEBM }

    data class Found(val url: String, val kind: Kind)

    private val EXT = mapOf(
        "m3u8" to Kind.HLS, "mpd" to Kind.DASH, "mp4" to Kind.MP4, "m4v" to Kind.MP4, "webm" to Kind.WEBM,
    )

    /** Ordem de preferência: HLS e DASH trazem todas as qualidades; depois MP4 e WebM (arquivo único). */
    private val ORDEM = listOf(Kind.HLS, Kind.DASH, Kind.MP4, Kind.WEBM)

    private val TAG_SRC = Regex("""<(?:video|source)\b[^>]*?\bsrc\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)

    /** Tipo do endereço pela extensão do caminho (a consulta `?x=` e o `#` não contam); null se não for vídeo ou não for http(s). */
    fun kindOf(url: String): Kind? {
        val u = url.trim()
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) return null
        val path = u.substringBefore('#').substringBefore('?')
        val name = path.substringAfterLast('/')
        if (!name.contains('.')) return null
        return EXT[name.substringAfterLast('.').lowercase()]
    }

    /** Endereços de `<video src>` e `<source src>` do HTML, já completos a partir de [base]. */
    fun fromHtml(html: String, base: String): List<String> =
        TAG_SRC.findAll(html).mapNotNull { m ->
            val raw = (m.groups[1]?.value ?: m.groups[2]?.value).orEmpty().trim().replace("&amp;", "&")
            if (raw.isEmpty() || raw.startsWith("blob:", true) || raw.startsWith("data:", true)) null else resolve(base, raw)
        }.toList()

    /** Dos [urls] (pedidos da página + HTML), os que são vídeo, sem repetir, o melhor primeiro (HLS, DASH, MP4, WebM; empate = ordem de chegada). */
    fun find(urls: List<String>): List<Found> =
        urls.mapNotNull { u -> kindOf(u)?.let { Found(u.trim(), it) } }
            .distinctBy { it.url }
            .sortedBy { ORDEM.indexOf(it.kind) }

    private fun resolve(base: String, ref: String): String? = try {
        URI(base).resolve(ref).toString()
    } catch (_: Exception) {
        null
    }
}
