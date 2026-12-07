package br.paulo.tvlauncher.player

/**
 * "Escolher a versão do arquivo" (Plex e Jellyfin/Emby), lacuna 4 de 07/12/2026 (Dispatch 1.0.19 tem).
 *
 * Porquê: o mesmo filme costuma estar no servidor em 4K e em 1080p; o app tocava sempre a primeira e a pessoa nem sabia
 * que havia outra. Para quê: TV mais fraca ou Wi-Fi ruim escolhe o 1080p (ou o contrário, a boa escolhe o 4K) em vez de
 * travar ou depender do servidor converter. Como: o servidor já lista as versões (Plex: vários "Media" no item; Jellyfin:
 * vários "MediaSources"); aqui só o texto de cada uma e a regra "só pergunta quando há mais de uma". Quem toca é a
 * MidiaRedeActivity, que mostra a lista e toca o endereço da versão escolhida (plex://...?p=<arquivo> ou
 * jellyfin://...?s=<fonte>).
 */
object VersoesArquivo {
    /** Uma versão tocável: o texto da lista e o endereço (sem token, como o resto: o token entra na hora de tocar). */
    data class Versao(val rotulo: String, val url: String)

    /** "4K", "1080p", "720p", "480p"; 0 ou ausente = sem texto. */
    fun resolucao(altura: Int?): String? = when {
        altura == null || altura <= 0 -> null
        altura >= 2000 -> "4K"
        altura >= 1400 -> "1440p"
        altura >= 1000 -> "1080p"
        altura >= 700 -> "720p"
        altura >= 540 -> "576p"
        else -> "480p"
    }

    /** A resolução que o Plex escreve em "videoResolution" ("4k", "1080", "720", "sd"), quando ele não manda a altura. */
    fun resolucaoPlex(v: String?): String? = when (v?.trim()?.lowercase()) {
        null, "" -> null
        "4k" -> "4K"
        "sd" -> "480p"
        else -> v.trim().takeIf { t -> t.all { it.isDigit() } }?.let { "${it}p" }
    }

    fun codec(c: String?): String? = when (val k = c?.trim()?.lowercase()) {
        null, "" -> null
        "h264", "avc" -> "H.264"
        "hevc", "h265" -> "HEVC"
        "av1" -> "AV1"
        "vp9" -> "VP9"
        else -> k.uppercase()
    }

    /** "8 Mbps" a partir de bits por segundo; abaixo de 1 Mbps, em "kbps". */
    fun taxa(bps: Long?): String? = when {
        bps == null || bps <= 0 -> null
        bps >= 1_000_000 -> "${Math.round(bps / 1_000_000.0)} Mbps"
        else -> "${Math.round(bps / 1_000.0)} kbps"
    }

    fun tamanho(bytes: Long?): String? = when {
        bytes == null || bytes <= 0 -> null
        bytes >= 1_000_000_000L -> String.format(java.util.Locale.US, "%.1f GB", bytes / 1_000_000_000.0)
        else -> "${Math.round(bytes / 1_000_000.0)} MB"
    }

    /** Junta as partes que existem: "4K · HEVC · MKV · 15 Mbps". Sem nenhuma, [reserva]. */
    fun rotulo(resolucao: String?, codec: String?, recipiente: String?, taxa: String?, tamanho: String?, reserva: String): String =
        listOf(resolucao, codec(codec), recipiente?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }, taxa, tamanho)
            .filterNotNull().filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { reserva }

    /** Duas versões com o mesmo texto ficam "… (2)": a pessoa precisa distinguir na lista. */
    fun distintas(l: List<Versao>): List<Versao> {
        val visto = HashMap<String, Int>()
        return l.map { v ->
            val n = (visto[v.rotulo] ?: 0) + 1
            visto[v.rotulo] = n
            if (n == 1) v else v.copy(rotulo = "${v.rotulo} ($n)")
        }
    }

    /** Só pergunta quando há mais de uma; uma só (ou nenhuma) toca direto, como sempre. */
    fun perguntar(l: List<Versao>) = l.size >= 2
}
