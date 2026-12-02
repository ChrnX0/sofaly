package br.paulo.tvlauncher.player

/**
 * Onde fica a miniatura da busca (◀ ▶ segurados) acima da barra de progresso, em pixels a partir da borda esquerda da
 * tela do player. Em árabe a barra enche da direita para a esquerda (o estilo de barra horizontal espelha em RTL), então
 * o ponto do vídeo também espelha. Puro (PlayerSeekThumbTest).
 */
object PlayerSeekThumb {
    fun left(barLeft: Int, barWidth: Int, at: Long, duration: Long, thumbWidth: Int, frameLeft: Int, frameWidth: Int, rtl: Boolean): Int {
        if (barWidth <= 0 || duration <= 0) return frameLeft
        val frac = (barWidth.toLong() * at.coerceIn(0, duration) / duration).toInt()
        val point = barLeft + if (rtl) barWidth - frac else frac
        val max = (frameLeft + frameWidth - thumbWidth).coerceAtLeast(frameLeft)
        return (point - thumbWidth / 2).coerceIn(frameLeft, max)
    }
}
