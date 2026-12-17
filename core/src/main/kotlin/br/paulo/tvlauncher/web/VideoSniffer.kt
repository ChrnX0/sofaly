package br.paulo.tvlauncher.web

/**
 * Achar o vídeo de uma página para o navegador do Sofaly (item 7 da lista do cleanyourtv, 01/12/2026).
 *
 * Porquê: no controle remoto, tocar num vídeo dentro de uma página (WebView) é ruim (cursor, tela pequena, sem
 * legenda nem retomar). Para quê: o navegador entrega o endereço do vídeo ao player do Sofaly, que já sabe tocar
 * http/HLS em tela cheia. Como: o navegador passa para cá cada endereço que a página pediu e os `<video>` que a
 * página mostra (lidos do DOM ao terminar de carregar, BrowserActivity.procurarVideoNaPagina); esta regra pura diz
 * quais são vídeo e qual vale mais. Só regra (sem Android, sem rede), testada em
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

    /** Tipo do endereço pela extensão do caminho (a consulta `?x=` e o `#` não contam); null se não for vídeo ou não for http(s). */
    fun kindOf(url: String): Kind? {
        val u = url.trim()
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) return null
        val path = u.substringAfter("://").substringBefore('#').substringBefore('?').substringAfter('/', "")
        if (path.isEmpty()) return null
        val name = path.substringAfterLast('/')
        if (!name.contains('.')) return null
        return EXT[name.substringAfterLast('.').lowercase()]
    }

    /** Dos [urls] (pedidos da página + HTML), os que são vídeo, sem repetir, o melhor primeiro (HLS, DASH, MP4, WebM; empate = ordem de chegada). */
    fun find(urls: List<String>): List<Found> =
        urls.mapNotNull { u -> kindOf(u)?.let { Found(u.trim(), it) } }
            .distinctBy { it.url }
            .sortedBy { ORDEM.indexOf(it.kind) }
}
