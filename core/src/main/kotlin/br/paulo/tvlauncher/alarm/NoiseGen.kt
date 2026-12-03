package br.paulo.tvlauncher.alarm

/**
 * Ruído para dormir gerado no próprio aparelho (03/12/2026): sem arquivo de áudio e sem licença de terceiros.
 * Lógica pura (sem Android): o [SonsDeDormir] só entrega os blocos a um AudioTrack.
 *
 * - WHITE: todas as frequências com a mesma força (chiado de chuva fina).
 * - PINK: mais grave que o branco, cai 3 dB por oitava (filtro de Paul Kellet; parece chuva forte e vento).
 * - BROWN: ainda mais grave, cai 6 dB por oitava (integra o branco com perda; parece trovão distante e ventilador).
 *
 * Volume de saída fixo e baixo ([AMPLITUDE]): quem controla o quanto toca é o volume da TV, e a descida do
 * [SonoSuave] nos últimos 5 min do timer desce o som junto (o AudioTrack usa o mesmo volume de mídia).
 */
class NoiseGen(val tipo: Tipo, seed: Long = 0x5EED5L) {
    enum class Tipo(val id: Int) {
        WHITE(1), PINK(2), BROWN(3);
        companion object { fun de(id: Int): Tipo? = entries.firstOrNull { it.id == id } }
    }

    private var estado = seed or 1L
    // Filtro rosa (Kellet) e integrador marrom.
    private var b0 = 0.0; private var b1 = 0.0; private var b2 = 0.0; private var b3 = 0.0; private var b4 = 0.0; private var b5 = 0.0; private var b6 = 0.0
    private var marrom = 0.0

    /** xorshift64*: rápido e igual em toda JVM (o mesmo seed dá o mesmo ruído, para testar). Devolve -1..1. */
    private fun branco(): Double {
        estado = estado xor (estado ushr 12); estado = estado xor (estado shl 25); estado = estado xor (estado ushr 27)
        val v = (estado * 2685821657736338717L) ushr 11   // 53 bits
        return v.toDouble() / (1L shl 52).toDouble() - 1.0
    }

    /** Enche [saida] (16 bits, mono) com [n] amostras. */
    fun preencher(saida: ShortArray, n: Int = saida.size) {
        for (i in 0 until n) {
            val w = branco()
            val x = when (tipo) {
                Tipo.WHITE -> w * 0.6
                Tipo.PINK -> {
                    b0 = 0.99886 * b0 + w * 0.0555179; b1 = 0.99332 * b1 + w * 0.0750759
                    b2 = 0.96900 * b2 + w * 0.1538520; b3 = 0.86650 * b3 + w * 0.3104856
                    b4 = 0.55000 * b4 + w * 0.5329522; b5 = -0.7616 * b5 - w * 0.0168980
                    val p = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362
                    b6 = w * 0.115926
                    p * 0.11
                }
                Tipo.BROWN -> {
                    marrom = (marrom + 0.02 * w) / 1.02
                    (marrom * 3.5).coerceIn(-1.0, 1.0)
                }
            }
            saida[i] = (x.coerceIn(-1.0, 1.0) * AMPLITUDE * Short.MAX_VALUE).toInt().toShort()
        }
    }

    companion object {
        /** Fração do fundo de escala: o ruído nunca passa de 35% (nem em pico), para não assustar quem dorme. */
        const val AMPLITUDE = 0.35
        const val TAXA_HZ = 22_050
    }
}
