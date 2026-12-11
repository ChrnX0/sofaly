package br.paulo.tvlauncher.input

/**
 * Lê o cabeçalho de um WAV PCM de 16 bits (o que o motor de voz grava em synthesizeToFile) para tocá-lo com um
 * AudioTrack no próprio processo. Boot da Sala (11/12/2026, v495678): o MediaPlayer levou 2,8 s só no prepare(), porque
 * o mediaserver ainda estava subindo ("OMX service is not available"); o AudioTrack não passa por ele.
 * Qualquer outra coisa (outro formato, arquivo cortado) devolve null e quem chama volta ao MediaPlayer.
 */
object WavPcm {
    /** Onde estão as amostras dentro do arquivo e como tocá-las. */
    data class Info(val sampleRate: Int, val channels: Int, val dataOffset: Int, val dataLength: Int)

    fun read(b: ByteArray): Info? {
        if (b.size < 12 || !tag(b, 0, "RIFF") || !tag(b, 8, "WAVE")) return null
        var pos = 12
        var rate = 0; var channels = 0; var bits = 0; var format = 0
        while (pos + 8 <= b.size) {
            val size = le32(b, pos + 4)
            val body = pos + 8
            when {
                tag(b, pos, "fmt ") -> {
                    if (size < 16 || body + 16 > b.size) return null
                    format = le16(b, body); channels = le16(b, body + 2); rate = le32(b, body + 4); bits = le16(b, body + 14)
                }
                tag(b, pos, "data") -> {
                    if (format != 1 || bits != 16 || channels !in 1..2 || rate !in 8000..48000) return null
                    // Motores que gravam em fluxo deixam o tamanho em 0, em -1 (todos os bits ligados) ou maior que o arquivo: vale o que existe.
                    val len = if (size <= 0) b.size - body else minOf(size, b.size - body)
                    val frame = 2 * channels
                    val inteiro = len - len % frame
                    return if (inteiro > 0) Info(rate, channels, body, inteiro) else null
                }
            }
            if (size < 0) return null
            // Blocos têm tamanho par (RIFF): um tamanho ímpar leva um byte de enchimento.
            val next = body.toLong() + size + (size and 1)
            if (next > b.size) return null
            pos = next.toInt()
        }
        return null
    }

    private fun tag(b: ByteArray, at: Int, t: String) =
        at + 4 <= b.size && (0 until 4).all { b[at + it] == t[it].code.toByte() }

    private fun le16(b: ByteArray, at: Int) = (b[at].toInt() and 0xff) or ((b[at + 1].toInt() and 0xff) shl 8)

    private fun le32(b: ByteArray, at: Int) = le16(b, at) or (le16(b, at + 2) shl 16)
}
