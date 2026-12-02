package br.paulo.tvlauncher.image

/**
 * O fator de redução em potência de 2 (`inSampleSize`) num lugar só (refatoração G, imagens, 02/12/2026). Antes, 11
 * lugares do app da TV escreviam o próprio laço "dobra enquanto...", cada um com a sua regra; os modos abaixo reproduzem EXATAMENTE
 * essas regras (o `SampleSizeTest` copia os laços antigos e compara numa grade de tamanhos). Puro: sem tipos do Android.
 *
 * Os modos "HALF" perguntam pelo tamanho JÁ dividido por 2 (`lado / (s * 2) >= alvo`): só dobra se a metade ainda alcança
 * o alvo. Divisão inteira, como nos laços antigos (inclusive para tamanho -1 de imagem que não abriu).
 */
object SampleSize {
    enum class Mode {
        /** Dobra enquanto a metade da largura E a metade da altura ainda alcançam o alvo (a imagem continua cobrindo o
         *  quadro alvo). Pôsteres de MidiaRedeActivity, PerfilAvatar, FundoMeuRegras, FotosProtetor, FotoPerfil. */
        BOTH_SIDES_HALF,

        /** Dobra enquanto a metade de QUALQUER lado ainda alcança o seu alvo; com alvo quadrado é o lado maior.
         *  Foto da MidiaRedeActivity (1920x1080), PluginsTv e PlayerLogos (lado). */
        ANY_SIDE_HALF,

        /** Só a largura: dobra enquanto a metade da largura ainda alcança o alvo. AppChannels, Fundos. */
        WIDTH_HALF,

        /** Dobra enquanto o lado maior ATUAL (não a metade) passa do alvo: no fim ele cabe no alvo. RecadoImagem. */
        LONG_SIDE_AT_MOST,
    }

    /**
     * O fator (1, 2, 4...) para uma imagem [srcW]x[srcH] e o alvo [targetW]x[targetH] (modos de um lado só usam
     * [targetW]). [maxLongSide]: depois da regra do modo, continua dobrando enquanto o lado maior reduzido passar dele
     * (o teto de FotoPerfil contra panorâmicas).
     */
    fun of(srcW: Int, srcH: Int, targetW: Int, targetH: Int, mode: Mode, maxLongSide: Int = Int.MAX_VALUE): Int {
        var s = 1
        when (mode) {
            Mode.BOTH_SIDES_HALF -> while (srcW / (s * 2) >= targetW && srcH / (s * 2) >= targetH) s *= 2
            Mode.ANY_SIDE_HALF -> while (srcW / (s * 2) >= targetW || srcH / (s * 2) >= targetH) s *= 2
            Mode.WIDTH_HALF -> while (srcW / (s * 2) >= targetW) s *= 2
            Mode.LONG_SIDE_AT_MOST -> while (maxOf(srcW, srcH) / s > targetW) s *= 2
        }
        if (maxLongSide != Int.MAX_VALUE) while (maxOf(srcW, srcH) / s > maxLongSide) s *= 2
        return s
    }

    /** Alvo quadrado (o mesmo lado para largura e altura). */
    fun of(srcW: Int, srcH: Int, target: Int, mode: Mode, maxLongSide: Int = Int.MAX_VALUE): Int =
        of(srcW, srcH, target, target, mode, maxLongSide)

    /**
     * Para o ajuste exato depois da amostragem ([Images.decodeSized] com `exactTarget`): o par (inDensity,
     * inTargetDensity) que leva a imagem reduzida por [sample] ao MENOR tamanho que ainda cumpre a garantia do modo
     * (BOTH: cobre o alvo; ANY: o lado que manda chega ao alvo; WIDTH: largura = alvo). Só encolhe, nunca amplia.
     * A escala é alvo/(lado/[sample]), sobre o lado JÁ reduzido, como o decodificador a aplica: com a divisão para baixo
     * (PNG, WebP) o lado sai exatamente no alvo; com a divisão para cima (JPEG) sai no alvo ou 1 px acima, nunca abaixo.
     * Null quando não vale a pena: o lado reduzido passa do alvo em menos de 10% (encolher pede um segundo bitmap durante
     * a decodificação, o pico de memória é "reduzido + alvo", e quase nada sobra no fim), ou o modo não tem ajuste
     * (LONG_SIDE_AT_MOST já cabe).
     */
    fun exactScale(srcW: Int, srcH: Int, targetW: Int, targetH: Int, mode: Mode, sample: Int): Pair<Int, Int>? {
        if (srcW <= 0 || srcH <= 0 || targetW <= 0 || targetH <= 0 || sample <= 0) return null
        // Qual lado define a escala: largura quando targetW/srcW >= targetH/srcH (BOTH, cobrir) ou <= (ANY, caber).
        val larguraManda = when (mode) {
            Mode.BOTH_SIDES_HALF -> targetW.toLong() * srcH >= targetH.toLong() * srcW
            Mode.ANY_SIDE_HALF -> targetW.toLong() * srcH <= targetH.toLong() * srcW
            Mode.WIDTH_HALF -> true
            Mode.LONG_SIDE_AT_MOST -> return null
        }
        val reduzido = (if (larguraManda) srcW else srcH) / sample
        val alvo = if (larguraManda) targetW else targetH
        if (alvo.toLong() * 11 >= reduzido.toLong() * 10) return null
        return reduzido to alvo
    }
}
