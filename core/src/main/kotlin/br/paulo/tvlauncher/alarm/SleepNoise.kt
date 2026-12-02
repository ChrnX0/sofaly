package br.paulo.tvlauncher.alarm

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Sons para dormir sem arquivo de áudio (02/12/2026): ruído branco, rosa, marrom e "chuva", gerados na hora.
 *
 * Porquê: o LetiHome Plus vende ruído branco e o Monet recebeu pedido de "som de chuva"; o Sofaly tem o timer de sono
 * (Desligamento) mas nada para tocar enquanto a pessoa adormece. Tocar arquivo traria licença e peso no APK.
 * Para quê: ligar "chuva por 30 minutos" e a TV desliga sozinha no fim, sem imagem acesa e sem anúncio.
 * Como: esta classe só gera as amostras (PCM 16 bits, mono, [RATE] Hz) de um trecho que emenda nele mesmo; o player
 * (:ui) repete o trecho em AudioTrack e o Desligamento existente apaga a TV. Lógica pura, determinística (semente) e testada na JVM.
 */
object SleepNoise {
    enum class Kind { WHITE, PINK, BROWN, RAIN }

    const val RATE = 22050
    /** Pico máximo das amostras (metade da escala): o volume da TV faz o resto e ruído nunca estoura. */
    const val PEAK = 16000
    private const val FADE = RATE / 2   // meio segundo de emenda entre o fim e o começo do trecho

    /** Nomes aceitos no adb/voz ("chuva", "branco", "rosa", "marrom" e os nomes em inglês); null = não existe. */
    fun parse(nome: String?): Kind? = when (nome?.trim()?.lowercase()) {
        "branco", "white" -> Kind.WHITE
        "rosa", "pink" -> Kind.PINK
        "marrom", "brown" -> Kind.BROWN
        "chuva", "rain" -> Kind.RAIN
        else -> null
    }

    /** Volume (0..1) no degrau [passo] de [degraus] da descida final: 1 no começo, 0 no último. */
    fun fadeVolume(passo: Int, degraus: Int): Float =
        if (degraus <= 0 || passo >= degraus) 0f else (1f - passo.toFloat() / degraus).coerceIn(0f, 1f)

    /** Um trecho de [seconds] segundos que repete sem estalo. Mesma semente, mesmas amostras. */
    fun loop(kind: Kind, seconds: Int = 12, seed: Long = 1L): ShortArray {
        require(seconds in 2..60) { "seconds fora de 2..60" }
        val n = seconds * RATE
        val raw = DoubleArray(n + FADE)
        val rnd = Rng(seed)
        when (kind) {
            Kind.WHITE -> for (i in raw.indices) raw[i] = rnd.next()
            Kind.PINK -> pink(raw, rnd)
            Kind.BROWN -> brown(raw, rnd)
            Kind.RAIN -> rain(raw, rnd)
        }
        // Emenda: o final extra ([n, n+FADE)) entra por cima do começo com curva de potência igual.
        val out = DoubleArray(n) { raw[it] }
        for (i in 0 until FADE) {
            val t = (i + 0.5) / FADE * PI / 2
            out[i] = raw[i] * sin(t) + raw[n + i] * cos(t)
        }
        var pico = 1e-9
        for (v in out) pico = maxOf(pico, abs(v))
        val k = PEAK / pico
        return ShortArray(n) { (out[it] * k).toInt().coerceIn(-PEAK, PEAK).toShort() }
    }

    /** Gerador simples e fixo (xorshift): java.util.Random mudaria de versão para versão e quebraria o teste de semente. */
    private class Rng(seed: Long) {
        private var s = if (seed == 0L) 0x9E3779B97F4A7C15uL.toLong() else seed
        /** Uniforme em [-1, 1). */
        fun next(): Double {
            s = s xor (s shl 13); s = s xor (s ushr 7); s = s xor (s shl 17)
            return (s ushr 11).toDouble() / (1L shl 52).toDouble() - 1.0
        }
    }

    /** Ruído rosa pelo filtro de Paul Kellet (3 dB a menos por oitava). */
    private fun pink(o: DoubleArray, r: Rng) {
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
        for (i in o.indices) {
            val w = r.next()
            b0 = 0.99886 * b0 + w * 0.0555179; b1 = 0.99332 * b1 + w * 0.0750759; b2 = 0.96900 * b2 + w * 0.1538520
            b3 = 0.86650 * b3 + w * 0.3104856; b4 = 0.55000 * b4 + w * 0.5329522; b5 = -0.7616 * b5 - w * 0.0168980
            o[i] = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362
            b6 = w * 0.115926
        }
    }

    /** Ruído marrom: integral "com vazamento" do branco (6 dB a menos por oitava, grave e macio). */
    private fun brown(o: DoubleArray, r: Rng) {
        var y = 0.0
        for (i in o.indices) { y = 0.995 * y + r.next() * 0.1; o[i] = y }
    }

    /** Chuva: ruído rosa sem o grave mais fundo, mais pingos curtos e aleatórios que estalam e somem. */
    private fun rain(o: DoubleArray, r: Rng) {
        pink(o, r)
        var lento = 0.0
        for (i in o.indices) { lento += 0.002 * (o[i] - lento); o[i] -= lento }   // tira o grave
        var pingo = 0.0
        for (i in o.indices) {
            if (r.next() > 0.9992) pingo = 1.0 + 1.5 * abs(r.next())
            o[i] += pingo * r.next() * 1.4
            pingo *= 0.985
        }
    }
}
