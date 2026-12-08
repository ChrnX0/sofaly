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
    private val CONTAINERS = setOf("mp4", "m4v", "m4a", "webm", "mp3", "ogg", "oga", "wav",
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

    /**
     * O aparelho de destino não alcança localhost nem 127.x: quem chama precisa servir o arquivo pelo IP da rede.
     * cast-9 (02/12/2026): o host agora é lido com colchetes de IPv6, ponto final e porta; reconhece ::1, ::ffff:127.x,
     * 0.0.0.0, `localhost.` e `*.localhost` e IPv4 escrito como número só (http://2130706433/). Não bloqueia link-local
     * (169.254.x, fe80::): pode ser o endereço válido de uma rede sem DHCP, e bloquear errado é pior que deixar passar.
     * Nunca resolve nome (sem DNS): só literais de IP e nomes de loopback.
     */
    fun isLocalHost(lowerUrl: String): Boolean {
        val host = hostOf(lowerUrl) ?: return false
        if (host == "localhost" || host.endsWith(".localhost")) return true
        if (host.all { it.isDigit() } && !(host.length > 1 && host.startsWith("0"))) {   // IPv4 como número único (decimal; com zero na frente é octal, abaixo)
            val n = host.toLongOrNull() ?: return false
            return n == 0L || (n ushr 24) == 127L
        }
        if (host.contains(':')) {                      // IPv6 literal (só hex, ':' e '.'; evita DNS)
            if (!host.all { it in '0'..'9' || it in 'a'..'f' || it == ':' || it == '.' || it == '%' }) return false
            val a = runCatching { java.net.InetAddress.getByName(host.substringBefore('%')) }.getOrNull() ?: return false
            return a.isLoopbackAddress || a.isAnyLocalAddress
        }
        // IPv4 pontuado, em qualquer grafia: o Java leria "0177.0.0.1" como decimal (177.0.0.1), a conexão de verdade como octal (127.0.0.1)
        return ipv4Antigo(host)?.let { (it ushr 24) == 127L || (it ushr 24) == 0L } ?: false
    }

    /**
     * Endereço de rede de casa ou do próprio aparelho: loopback, 10/8, 172.16/12, 192.168/16, 169.254/16 (link-local),
     * IPv6 fc00::/7 e fe80::/10, nome sem ponto e `.local`/`.lan`/`.home.arpa`. Segurança (04/12/2026): uma lista IPTV de
     * fora não pode mandar a TV buscar (e repassar) coisas do roteador, de câmeras ou do painel de outra TV. Nunca resolve
     * nome: um nome público que aponte para IP de casa não é pego aqui (rebinding de DNS: limite conhecido).
     */
    fun isPrivateHost(lowerUrl: String): Boolean {
        if (isLocalHost(lowerUrl)) return true
        val host = hostOf(lowerUrl) ?: return false
        if (host.contains(':')) {
            if (!host.all { it in '0'..'9' || it in 'a'..'f' || it == ':' || it == '.' || it == '%' }) return false
            val a = runCatching { java.net.InetAddress.getByName(host.substringBefore('%')) }.getOrNull() ?: return false
            return a.isSiteLocalAddress || a.isLinkLocalAddress || (a.address.size == 16 && (a.address[0].toInt() and 0xFE) == 0xFC)
        }
        ipv4Antigo(host)?.let { n ->
            val a = (n ushr 24).toInt(); val b = ((n ushr 16) and 255).toInt()
            return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254)
        }
        if (host.all { it.isDigit() || it == '.' }) return false   // IPv4 público
        return '.' !in host || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")
    }

    /** Só loopback e link-local (169.254/16, fe80::/10): nunca é um servidor legítimo de mídia na casa. */
    fun isLoopbackOrLinkLocal(lowerUrl: String): Boolean {
        if (isLocalHost(lowerUrl)) return true
        val host = hostOf(lowerUrl) ?: return false
        if (host.contains(':')) return runCatching { java.net.InetAddress.getByName(host.substringBefore('%')).isLinkLocalAddress }.getOrDefault(false)
        return ipv4Antigo(host)?.let { (it ushr 16) == 0xA9FEL } ?: false
    }

    /** O IPv4 do host como número de 32 bits (decimal, hexa, octal, 2 ou 3 partes), ou null se não for IPv4. */
    fun ipv4Valor(host: String): Long? = ipv4Antigo(host)

    /**
     * Formas que o navegador e o `inet_aton` aceitam e o teste acima não via: partes em hexa (`0x7f.1`), octal (`0177.0.0.1`)
     * e de 2 ou 3 partes (`127.1`, `127.0.1`). Todas chegam a 127.0.0.1 numa conexão de verdade, então o alvo "local" passava
     * por "estranho". Devolve o endereço como número de 32 bits, ou null se o texto não é desse tipo.
     */
    private fun ipv4Antigo(host: String): Long? {
        val partes = host.split('.')
        if (partes.size !in 1..4 || partes.any { it.isEmpty() }) return null
        val n = partes.map { p ->
            when {
                p.startsWith("0x") && p.length > 2 && p.drop(2).all { it in '0'..'9' || it in 'a'..'f' } -> p.drop(2).toLongOrNull(16)
                p.length > 1 && p.startsWith("0") && p.all { it in '0'..'7' } -> p.toLongOrNull(8)
                p.all { it in '0'..'9' } -> p.toLongOrNull()
                else -> null
            } ?: return null
        }
        // Todas as partes menos a última são bytes; a última preenche o que sobra (inet_aton).
        for (i in 0 until n.size - 1) if (n[i] !in 0..255) return null
        val sobra = 4 - (n.size - 1)
        if (n.last() !in 0 until (1L shl (8 * sobra))) return null
        var r = n.last()
        for (i in 0 until n.size - 1) r = r or (n[i] shl (8 * (3 - i)))
        return r
    }

    /** Host da URL em minúsculo, sem usuário, porta, colchetes nem ponto final; null se não achar. */
    fun hostOf(lowerUrl: String): String? {
        val rest = lowerUrl.substringAfter("://", "")
        if (rest.isEmpty()) return null
        val auth = rest.substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
        val host = if (auth.startsWith("[")) auth.substring(1).substringBefore(']') else auth.substringBefore(':')
        return host.trimEnd('.').ifEmpty { null }
    }
}
