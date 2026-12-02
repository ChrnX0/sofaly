package br.paulo.tvlauncher.cast

/**
 * Diz ANTES de transmitir se o receptor padrão vai tocar aquela mídia, para o botão não prometer o que falha.
 * Porquê: o aparelho baixa a URL sozinho; DRM, cabeçalhos exigidos e codecs fora da lista só aparecem como tela preta.
 * Para quê: mostrar o motivo honesto ("este canal exige cabeçalhos") em vez de um erro mudo.
 * Como: regras puras sobre dados que o Sofaly já tem (URL, contêiner, codec, DRM, cabeçalhos do canal).
 * Liga com: player (catálogo Xtream/M3U com Referer/User-Agent), [CastSession] (só começa se [Verdict.Ok]).
 *
 * Fontes (conferidas em 02/12/2026):
 * - Formatos, DRM e CORS: developers.google.com/cast/docs/media (DRM exige receptor próprio; adaptativo exige CORS).
 * - Referer é cabeçalho proibido em requisições de navegador (Fetch Standard, "forbidden request-header"); o Web
 *   Receiver roda em Chromium. A doc de Web Receiver só mostra ajuste de requisição (PlaybackConfig.*RequestHandler)
 *   em receptor próprio e NÃO documenta nada de cabeçalhos para o receptor padrão. Por isso: mídia que exige
 *   cabeçalho = [Verdict.NeedsHeaders], sem promessa. Só muda com receptor próprio (tamanho G) e teste real.
 */
object CastCompat {
    enum class Verdict { Ok, Drm, NeedsHeaders, NotHttp, LocalOnly, Container, Codec }

    data class Media(
        val url: String,
        /** Extensão ou tipo: "mp4", "m3u8", "mkv", "audio/mpeg"... (minúsculo, sem ponto). */
        val container: String? = null,
        val videoCodec: String? = null,      // "h264", "hevc", "vp9", "av1"...
        val drm: Boolean = false,
        /** Cabeçalhos que o catálogo exige para a URL tocar (Referer, User-Agent, Authorization...). */
        val requiredHeaders: Map<String, String> = emptyMap(),
    )

    /** Modelo anunciado pelo aparelho no mDNS (campo "md" do _googlecast._tcp), ex.: "Chromecast", "Chromecast Ultra". */
    private val HEVC_VP9_MODELS = listOf("ultra", "google tv")
    private val CONTAINERS = setOf("mp4", "m4v", "m4a", "ts", "m2ts", "mpegts", "webm", "mp3", "ogg", "oga", "wav",
        "m3u8", "mpd", "jpg", "jpeg", "png", "gif", "webp", "bmp", "mpeg", "aac", "flac", "opus")

    fun check(m: Media, deviceModel: String? = null): Verdict {
        val u = m.url.trim().lowercase()
        if (!(u.startsWith("http://") || u.startsWith("https://"))) return Verdict.NotHttp
        if (isLocalHost(u)) return Verdict.LocalOnly
        if (m.drm) return Verdict.Drm
        if (m.requiredHeaders.isNotEmpty()) return Verdict.NeedsHeaders
        val c = m.container?.lowercase()?.substringAfterLast('/')?.removePrefix(".")
        if (c != null && c !in CONTAINERS && c !in setOf("mpeg", "x-mpegurl", "vnd.apple.mpegurl", "dash+xml")) return Verdict.Container
        val v = m.videoCodec?.lowercase()
        if (v != null && v in setOf("hevc", "h265", "vp9", "av1")) {
            val md = deviceModel?.lowercase()
            // Modelo desconhecido: não bloquear (pode ser Ultra/Google TV); o teste real decide.
            if (md != null && HEVC_VP9_MODELS.none { it in md }) return Verdict.Codec
        }
        return Verdict.Ok
    }

    /** O aparelho de destino não alcança localhost nem 127.x: quem chama precisa servir o arquivo pelo IP da rede. */
    fun isLocalHost(lowerUrl: String): Boolean {
        val host = lowerUrl.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@')
            .substringBefore(':')
        return host == "localhost" || host.startsWith("127.") || host == "::1" || host == "[::1]" || host == "0.0.0.0"
    }
}
