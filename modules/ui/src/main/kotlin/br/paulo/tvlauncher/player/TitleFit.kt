package br.paulo.tvlauncher.player

/**
 * Quanto o título da coluna (Filmes, Séries, TV) encolhe para caber ao lado da busca e do filtro (vieses, 15/12/2026).
 *
 * Antes só a letra encolhia, até 70%, e o azulejo do mundo ficava do tamanho cheio: nas telas com dados de CI
 * "Filmes" saía "Film…" e "Movies" saía "Mov…" (o azulejo come ~46 dp dos ~100 livres). Agora letra e azulejo
 * encolhem juntos, na mesma proporção, até [PISO]; só abaixo disso entram as reticências.
 *
 * Conta pura (sem View) para ter teste na JVM.
 */
object TitleFit {
    /** Menor escala aceita: 60% de 32 sp ainda é ~19 sp, maior que o texto das linhas da coluna. */
    const val PISO = 0.6f

    /**
     * @param livre largura que sobra dentro do título (sem o padding de fora), em px.
     * @param texto largura do texto na letra cheia, em px.
     * @param icone lado do azulejo na letra cheia, em px (0 = sem azulejo).
     * @param vao espaço fixo entre o azulejo e o texto, em px (não encolhe).
     * @return a escala de 0.6 a 1 para letra e azulejo.
     */
    fun escala(livre: Float, texto: Float, icone: Float, vao: Float): Float {
        if (livre <= 0f || texto <= 0f) return 1f
        val fixo = if (icone > 0f) vao else 0f
        val cheio = texto + icone + fixo
        if (cheio <= livre) return 1f
        // 3% de folga: a medida da TextPaint e o corte do TextView diferem por arredondamento.
        val s = (livre * 0.97f - fixo) / (texto + icone)
        return s.coerceIn(PISO, 1f)
    }
}
