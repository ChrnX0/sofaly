package br.paulo.tvlauncher.home

/**
 * Uma regra só para "quanto já foi visto" na HOME (revisão de 30/11/2026, itens 41 e 44): antes o limiar estava escrito de
 * 4 jeitos e a fração de 4 outros, e o mesmo filme podia ter "1%" no texto e nenhuma barra no card.
 *
 * - [fraction]: posição/duração em 0..1, ou null quando não há duração (rádio ao vivo, app que não informa).
 * - [shown]: a fração que vira barra e "%" no texto; abaixo de 1% (mal começou) ou a partir de 99,5% (acabou) não mostra.
 */
object ProgressRules {
    const val MIN = 0.01f
    const val MAX = 0.995f

    fun fraction(pos: Long, dur: Long): Float? = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else null

    fun shown(p: Float?): Float? = p?.takeIf { it >= MIN && it < MAX }
}
