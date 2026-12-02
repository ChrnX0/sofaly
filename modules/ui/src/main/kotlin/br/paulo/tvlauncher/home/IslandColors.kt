package br.paulo.tvlauncher.home

/**
 * Cores da Ilha (a barra de cima da HOME) que outras telas repetem: a pílula da hora da Moldura usa o mesmo ponto calmo.
 * Refatoração G, 02/12/2026: a cor morava só no MainActivity (ILHA_PONTO_CALMO) e a Moldura, no :ui, não enxerga o :app.
 * O IslandColorsTest confere que as duas são a mesma cor até o MainActivity passar a usar esta.
 */
object IslandColors {
    /** Ponto da Ilha sem nada a avisar: branco apagado (laranja = foco). */
    const val CALM_DOT = 0x99FFF3E6.toInt()
}
