package br.paulo.tvlauncher.cast

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Legenda ao lado do arquivo ("Filme.mp4" + "Filme.pt-BR.srt") pronta para o Chromecast.
 * Porquê: o receptor padrão só lê legenda em WebVTT (ou TTML) e por um endereço com CORS; o .srt do pendrive não serve como está,
 * e antes desta peça a legenda ficava para trás em silêncio ao transmitir.
 * Para quê: quem transmite um filme do pendrive ou da pasta da TV vê a legenda na outra TV sem ligar nada lá.
 * Como: lê os bytes (UTF-8, ou Windows-1252 quando não é UTF-8 válido), troca vírgula por ponto nos tempos, tira marcas de estilo
 * do ASS que o SRT às vezes traz e põe o cabeçalho WEBVTT. ASS/SSA vira só texto com tempo ([fromAss]): cores, posição e efeitos se perdem.
 * Liga com: [CastProtocol.load] (a faixa), [CastFileServer] (serve com CORS), LegendaAoLado (acha o arquivo), CastFiles no :ui.
 */
object CastSubtitle {
    /** Acima disto não é legenda (ou é lixo): não lemos para a memória. */
    const val MAX_BYTES = 2L * 1024 * 1024

    fun decode(bytes: ByteArray): String {
        val utf8 = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        return try { utf8.decode(ByteBuffer.wrap(bytes)).toString() } catch (e: CharacterCodingException) { String(bytes, charset("windows-1252")) }
            .removePrefix("\uFEFF")
    }

    private val TEMPO = Regex("""(?<![\d:])(\d{1,2}:)?(\d{1,2}):(\d{2})[,.](\d{1,3})""")

    /** SRT -> WebVTT. Texto que já é WebVTT volta como veio (só normaliza as quebras de linha). */
    fun toVtt(srt: String): String {
        val t = srt.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        if (t.trimStart().startsWith("WEBVTT")) return t
        if ("[Events]" in t) return fromAss(t)
        val corpo = t.lines().joinToString("\n") { l ->
            if ("-->" in l) l.replace(TEMPO) { m ->
                val h = (m.groupValues[1].removeSuffix(":").ifEmpty { "0" }).padStart(2, '0')
                "$h:${m.groupValues[2].padStart(2, '0')}:${m.groupValues[3]}.${m.groupValues[4].padEnd(3, '0')}"
            } else l.replace(Regex("""\{\\[^}]*}"""), "")
        }
        return "WEBVTT\n\n" + corpo.trim() + "\n"
    }

    /**
     * ASS/SSA -> WebVTT, só o texto: lê o `Format:` de `[Events]` para achar Start, End e Text (a ordem varia), ignora `Comment:`,
     * tira os blocos `{...}` de estilo, vira `\N` e `\n` em quebra de linha e `\h` em espaço; tempos `h:mm:ss.cc` viram `hh:mm:ss.ccc`.
     */
    fun fromAss(ass: String): String {
        var campos: List<String>? = null
        var emEventos = false
        val cues = ArrayList<Triple<String, String, String>>()
        for (linha in ass.replace("\r\n", "\n").replace('\r', '\n').lines()) {
            val l = linha.trim()
            if (l.startsWith("[")) { emEventos = l.equals("[Events]", ignoreCase = true); continue }
            if (!emEventos) continue
            if (l.startsWith("Format:", ignoreCase = true)) { campos = l.substringAfter(':').split(',').map { it.trim().lowercase() }; continue }
            if (!l.startsWith("Dialogue:", ignoreCase = true)) continue
            val f = campos ?: continue
            val partes = l.substringAfter(':').trimStart().split(',', limit = f.size)
            val ini = f.indexOf("start"); val fim = f.indexOf("end"); val tx = f.indexOf("text")
            if (partes.size != f.size || ini < 0 || fim < 0 || tx < 0) continue
            val texto = partes[tx].replace(Regex("""\{[^}]*}"""), "").replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ").trim()
            val a = assTempo(partes[ini]) ?: continue; val b = assTempo(partes[fim]) ?: continue
            if (texto.isNotEmpty()) cues += Triple(a, b, texto)
        }
        return "WEBVTT\n\n" + cues.sortedBy { it.first }.joinToString("\n") { (a, b, t) -> "$a --> $b\n$t\n" }
    }

    private fun assTempo(v: String): String? {
        val m = Regex("""^\s*(\d+):(\d{2}):(\d{2})[.](\d{1,3})\s*$""").find(v) ?: return null
        return "${m.groupValues[1].padStart(2, '0')}:${m.groupValues[2]}:${m.groupValues[3]}.${m.groupValues[4].padEnd(3, '0')}"
    }

    /** Escolhe a legenda a mandar entre as achadas ao lado: a do idioma da TV, senão a sem idioma no nome, senão a primeira. Só SRT/VTT. */
    fun escolher(achadas: List<br.paulo.tvlauncher.player.LegendaAoLado.Achada>, idiomaDaTv: String): br.paulo.tvlauncher.player.LegendaAoLado.Achada? {
        val boas = achadas.filter { it.mime == "application/x-subrip" || it.mime == "text/vtt" || it.mime == "text/x-ssa" }
        val lang = idiomaDaTv.substringBefore('-').lowercase()
        return boas.firstOrNull { it.idioma?.substringBefore('-')?.lowercase() == lang }
            ?: boas.firstOrNull { it.idioma == null }
            ?: boas.firstOrNull()
    }
}
