package br.paulo.tvlauncher.home

/**
 * As medidas da cruz que o Estilo também usa nas listas das outras telas (refatoração G, 01/12/2026). Moravam no
 * companion da HomeCruz, que fica no :app; aqui qualquer módulo as enxerga (o Estilo inclusive, quando descer do :app). A HomeCruz aponta os mesmos nomes para cá,
 * então o valor continua num lugar só.
 */
object CrossLook {
    const val PONTO = 10            // ponto laranja à esquerda do nome do escolhido (era uma barra embaixo dele)
    const val FONTE_ROTULO = 22f    // nome da categoria em foco (estudo da HOME, 18/11/2026: 20 -> 22)
    const val COR_SUB = 0xFFE2D8CF.toInt()
    // ---- transparência dos vizinhos na coluna (posição relativa -> alfa)
    // Estudo da HOME (18/11/2026): nenhum nome visível abaixo de 0,6, que a 3 m some (era 0,5 em cima e 0,35 no 3º).
    private val ALFA_NORMAL = mapOf(-1 to 0.6f, 1 to 0.9f, 2 to 0.72f, 3 to 0.6f)
    // Alto contraste (crítica de design 19/11/2026): nada apagado demais; a distância do foco fica só na escala.
    private val ALFA_CONTRASTE = mapOf(-1 to 0.9f, 1 to 1f, 2 to 0.95f, 3 to 0.9f)
    /** Alfa por distância do foco; [altoContraste] vem do Estilo (quem chama passa, para este arquivo não depender dele). */
    fun alfaColuna(altoContraste: Boolean): Map<Int, Float> =
        (if (altoContraste) ALFA_CONTRASTE else ALFA_NORMAL).filterKeys { it <= CrossRhythm.atual.vizinhos }
}
