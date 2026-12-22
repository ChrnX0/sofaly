package br.paulo.tvlauncher

/**
 * O teclado NUMÉRICO do Google na TV abre por cima da tela mas diz ao app que tem altura zero (Sala, 22/12/2026, medido:
 * desenhado de 602 a 1080 px, recuo informado 0). O Android então deixa a pergunta no centro, com "Cancelar" coberto. Sem a
 * altura não há conta exata: a [CaixaTv] vai para o alto e usa só a parte que esse teclado deixa livre.
 */
object TecladoSemAltura {
    /** Parte de cima da tela que fica livre: o teclado medido começa em 55,7% da altura. */
    private const val LIVRE = 0.55f
    /** Folga entre a caixa e a borda de cima. Embaixo a folga já está em [LIVRE] (0,55 contra os 0,557 medidos). */
    const val MARGEM_DP = 8
    const val ESPERA_MS = 300L

    private fun livre(tela: Int) = (tela * LIVRE).toInt()

    /**
     * A caixa está na área do teclado? Só se continua no meio da tela: quando o teclado diz a altura, o Android já a pôs
     * acima dele, e aí não se mexe em nada.
     */
    fun cobre(topo: Int, altura: Int, tela: Int): Boolean =
        altura > 0 && topo + altura > livre(tela) && topo + altura / 2 >= tela * 0.45f

    /** Altura máxima da caixa, em px, descontada a margem de cima. */
    fun teto(tela: Int, margem: Int): Int = livre(tela) - margem
}
