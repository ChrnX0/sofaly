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
 * do ASS que o SRT às vezes traz e põe o cabeçalho WEBVTT. Só SRT e VTT; ASS/SSA tem estilo demais e fica de fora (honesto: sem legenda).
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
        val corpo = t.lines().joinToString("\n") { l ->
            if ("-->" in l) l.replace(TEMPO) { m ->
                val h = (m.groupValues[1].removeSuffix(":").ifEmpty { "0" }).padStart(2, '0')
                "$h:${m.groupValues[2].padStart(2, '0')}:${m.groupValues[3]}.${m.groupValues[4].padEnd(3, '0')}"
            } else l.replace(Regex("""\{\\[^}]*}"""), "")
        }
        return "WEBVTT\n\n" + corpo.trim() + "\n"
    }

    /** Escolhe a legenda a mandar entre as achadas ao lado: a do idioma da TV, senão a sem idioma no nome, senão a primeira. Só SRT/VTT. */
    fun escolher(achadas: List<br.paulo.tvlauncher.player.LegendaAoLado.Achada>, idiomaDaTv: String): br.paulo.tvlauncher.player.LegendaAoLado.Achada? {
        val boas = achadas.filter { it.mime == "application/x-subrip" || it.mime == "text/vtt" }
        val lang = idiomaDaTv.substringBefore('-').lowercase()
        return boas.firstOrNull { it.idioma?.substringBefore('-')?.lowercase() == lang }
            ?: boas.firstOrNull { it.idioma == null }
            ?: boas.firstOrNull()
    }
}
