package br.paulo.tvlauncher.home

/**
 * Home que vai escurecendo (Paulo, 28/11/2026: "aquela tela que aparece ao esmaecer a home antes de entrar no descanso...
 * eu curto ela... conforme o tempo ela vai esmaecendo mais e mais até ficar bem escura").
 * Por quê: o descanso de tela trocava a home por outra tela; a pessoa prefere ver a própria home, viva, só mais escura.
 * Como: passado o tempo do descanso do Android sem ninguém mexer, um véu preto entra já em [PRIMEIRO] (o mesmo susto suave
 * do "dim" do Android) e sobe devagar até [MAXIMO] em [RAMPA_MS]. Regra pura (testada na JVM); quem desenha é o HomeDimmer.
 */
object HomeDimRule {
    /** De quanto em quanto tempo a home confere o tempo parado. */
    const val TICK_MS = 10_000L
    /** Do primeiro véu até o mais escuro. */
    const val RAMP_MS = 10 * 60_000L
    const val PRIMEIRO = 0.35f
    const val MAXIMO = 0.88f
    /** O deslocamento de poucos pixels (contra marcar a tela) muda a cada 2 min. */
    const val SHIFT_EVERY_MS = 2 * 60_000L

    /**
     * Opacidade do véu. [inicioMs] = tempo do descanso do Android (SCREEN_OFF_TIMEOUT); 0, negativo ou "nunca"
     * ([Int.MAX_VALUE]) = não escurece.
     */
    fun alpha(paradoMs: Long, inicioMs: Long): Float {
        if (inicioMs <= 0 || inicioMs >= Int.MAX_VALUE || paradoMs < inicioMs) return 0f
        val f = ((paradoMs - inicioMs).toFloat() / RAMP_MS).coerceIn(0f, 1f)
        return PRIMEIRO + (MAXIMO - PRIMEIRO) * f
    }

    /** Deslocamento em passos (-1, 0 ou 1 em x e y), girando a cada [SHIFT_EVERY_MS] enquanto o véu está lá. */
    fun shift(paradoMs: Long, inicioMs: Long): Pair<Int, Int> {
        if (alpha(paradoMs, inicioMs) == 0f) return 0 to 0
        val passos = listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)
        return passos[(((paradoMs - inicioMs) / SHIFT_EVERY_MS) % passos.size).toInt()]
    }
}
