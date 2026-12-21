package br.paulo.tvlauncher.cast

/**
 * Decide, antes de abrir qualquer conexão, se um vídeo do Sofaly pode ir para um Chromecast e como (tipo de conteúdo, ao vivo).
 * Porquê: o Chromecast busca o vídeo SOZINHO na internet; endereço da casa, DRM ou lista que exige User-Agent não tocam
 * lá, e descobrir isso só depois do envio deixa a TV de destino numa tela preta.
 * Para quê: o botão "Transmitir para a TV" do player avisa na hora (com o motivo) em vez de mandar e falhar.
 * Como: monta o [CastCompat.Media] e delega a conta a [CastCompat.check]; o tipo vem da extensão da URL (sem baixar nada).
 * Liga com: [CastCompat] (as regras), [CastSession.Job] (o que vai ao aparelho), [CastSender] (quem envia).
 */
object CastPlan {
    sealed class Result {
        data class Ok(val job: CastSession.Job) : Result()
        data class Blocked(val why: CastCompat.Verdict) : Result()
    }

    private val TS_EXTS = setOf("ts", "m2ts", "mpegts")

    fun of(
        url: String, userAgent: String = "", live: Boolean, title: String? = null, imageUrl: String? = null,
        deviceModel: String? = null, startSeconds: Double? = null,
        /** Rádio: sem extensão no endereço, o tipo vem do codec do catálogo ("MP3", "AAC+", "OGG"...). */
        audio: Boolean = false, codec: String = "",
    ): Result {
        var ext = extensionOf(url)
        var addr = url.trim()
        // MPEG-TS solto por http NÃO abre no receptor padrão (Sala, 03/12/2026): o Xtream serve o mesmo canal em HLS trocando
        // a extensão de /live/usuario/senha/id.ts por .m3u8; fora desse padrão (ou sem extensão ao vivo) o aviso é honesto.
        if (!audio && addr.lowercase().startsWith("http") && (ext in TS_EXTS || (ext == null && live))) {
            val path = addr.substringBefore('#').substringBefore('?')
            if (ext == "ts" && "/live/" in path) {
                addr = path.removeSuffix(path.substringAfterLast('.')) + "m3u8" + addr.substring(path.length)
                ext = "m3u8"
            } else return Result.Blocked(CastCompat.Verdict.Container)
        }
        val headers = if (userAgent.isNotBlank()) mapOf("User-Agent" to userAgent) else emptyMap()
        val v = CastCompat.check(CastCompat.Media(addr, container = ext, requiredHeaders = headers), deviceModel)
        if (v != CastCompat.Verdict.Ok) return Result.Blocked(v)
        return Result.Ok(CastSession.Job(addr, contentTypeFor(ext, live, audio, codec), live, title, imageUrl, startSeconds))
    }

    /** Arquivo desta TV com este nome toca no receptor padrão? (decide pelo nome, antes de publicar o arquivo na rede da casa.) */
    fun localFileOk(name: String): Boolean =
        of("http://cast.exemplo/" + CastShare.safeName(name), live = false) is Result.Ok

    /** Extensão do caminho (sem consulta nem fragmento), em minúsculas; null se não tem (ex.: http://servidor:80/usuario/senha/123). */
    fun extensionOf(url: String): String? {
        val path = url.trim().substringBefore('#').substringBefore('?').substringAfter("://").substringAfter('/', "")
        val last = path.substringAfterLast('/')
        val dot = last.lastIndexOf('.')
        return if (dot in 0 until last.length - 1) last.substring(dot + 1).lowercase().takeIf { it.length <= 5 } else null
    }

    /** Sem extensão, canal ao vivo de lista IPTV costuma ser MPEG-TS; vídeo avulso, MP4. */
    fun contentTypeFor(ext: String?, live: Boolean, audio: Boolean = false, codec: String = ""): String = when (ext) {
        "m3u8" -> "application/x-mpegURL"
        "mpd" -> "application/dash+xml"
        "ts", "m2ts", "mpegts" -> "video/mp2t"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "aac" -> "audio/aac"
        "m4a" -> "audio/mp4"
        "ogg", "oga", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        else -> if (audio) audioByCodec(codec) else if (live) "video/mp2t" else "video/mp4"
    }

    /** Rádio da internet sem extensão: a maioria é MP3; AAC e Ogg se o catálogo disser. */
    fun audioByCodec(codec: String): String {
        val c = codec.lowercase()
        return when {
            "aac" in c -> "audio/aac"
            "ogg" in c || "vorbis" in c || "opus" in c -> "audio/ogg"
            else -> "audio/mpeg"
        }
    }
}
