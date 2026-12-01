package br.paulo.tvlauncher

/**
 * O salto de capítulo (⏭/⏮), uma regra só para o vídeo (player.Capitulos, MKV) e o podcast (listen.Capitulos).
 * Antes eram duas cópias da mesma conta (inteligência global, 30/11/2026), e uma correção numa não chegava na outra.
 * Recebe só onde cada capítulo começa (em ordem); quem chama converte a falta de destino como precisar.
 */
object ChapterJump {
    /** Folga do ⏭: o seek cai um pouco antes do começo pedido; sem ela, o 2º ⏭ repetia o mesmo capítulo. */
    const val FOLGA_MS = 1_000L

    /** Passados disso dentro do capítulo, o ⏮ volta ao começo dele (como faixa de música ou DVD); antes, ao anterior. */
    const val VOLTA_AO_COMECO_MS = 3_000L

    /** Começo do próximo capítulo depois de [posMs], ou null (já no último). */
    fun next(starts: List<Long>, posMs: Long): Long? = starts.firstOrNull { it > posMs + FOLGA_MS }

    /** Começo do capítulo atual ou do anterior (ver [VOLTA_AO_COMECO_MS]); null antes do primeiro. */
    fun previous(starts: List<Long>, posMs: Long): Long? {
        val i = starts.indexOfLast { it <= posMs }
        if (i < 0) return null
        return if (posMs - starts[i] > VOLTA_AO_COMECO_MS || i == 0) starts[i] else starts[i - 1]
    }
}
