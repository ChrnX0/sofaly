package br.paulo.tvlauncher.home

/**
 * Home que vai escurecendo (Paulo, 28/11/2026: "aquela tela que aparece ao esmaecer a home antes de entrar no descanso...
 * eu curto ela... conforme o tempo ela vai esmaecendo mais e mais até ficar bem escura").
 * Por quê: o descanso de tela trocava a home por outra tela; a pessoa prefere ver a própria home, viva, só mais escura.
 * "O esmaecer" (Paulo, 28/11/2026) = o modo ambiente da cruz: depois de X minutos escolhidos nas Configurações somem os
 * elementos da home, um véu escuro fica entre o fundo e um relógio com data e clima no canto de baixo à direita. Antes o
 * descanso de tela vinha depois; agora o véu entra em [PRIMEIRO] e sobe devagar até [MAXIMO] em [RAMP_MS], e o relógio
 * apaga junto até [RELOGIO_MIN]. Regra pura (testada na JVM); quem desenha é o HomeDimmer.
 */
object HomeDimRule {
    /** De quanto em quanto tempo a home confere o tempo parado. */
    const val TICK_MS = 10_000L
    /** Do primeiro véu até o mais escuro, quando não há hora de desligar (o "Desligar sozinha" em Nunca). */
    const val RAMP_MS = 20 * 60_000L
    /** A rampa mais curta, quando o desligar vem logo depois do esmaecer. */
    const val RAMP_MIN_MS = 5 * 60_000L

    /**
     * Quanto dura o escurecer (Paulo, 28/11/2026: "gradualmente o fundo vai esmaecendo até dar o tempo de desligar a
     * tela"): do esmaecer até o "Desligar sozinha" ([desligarMs] sem tecla; 0 = nunca → [RAMP_MS]).
     */
    fun rampa(inicioMs: Long, desligarMs: Long): Long =
        if (desligarMs <= 0 || desligarMs <= inicioMs) RAMP_MS else (desligarMs - inicioMs).coerceAtLeast(RAMP_MIN_MS)
    const val PRIMEIRO = 0.35f
    const val MAXIMO = 0.88f
    /** O relógio do canto também apaga, mas fica legível. */
    const val RELOGIO_MIN = 0.55f
    /** O deslocamento de poucos pixels (contra marcar a tela) muda a cada 2 min. */
    const val SHIFT_EVERY_MS = 2 * 60_000L

    /**
     * Opacidade do véu. [inicioMs] = tempo do ambiente escolhido nas Configurações; 0, negativo ou "nunca"
     * ([Int.MAX_VALUE]) = não escurece.
     */
    fun alpha(paradoMs: Long, inicioMs: Long, rampaMs: Long = RAMP_MS): Float {
        if (inicioMs <= 0 || inicioMs >= Int.MAX_VALUE || paradoMs < inicioMs) return 0f
        val f = ((paradoMs - inicioMs).toFloat() / rampaMs.coerceAtLeast(1)).coerceIn(0f, 1f)
        return PRIMEIRO + (MAXIMO - PRIMEIRO) * f
    }

    /** Opacidade do relógio do canto: 1 quando o véu entra, [RELOGIO_MIN] no mais escuro. */
    fun relogio(paradoMs: Long, inicioMs: Long, rampaMs: Long = RAMP_MS): Float {
        val a = alpha(paradoMs, inicioMs, rampaMs)
        if (a == 0f) return 1f
        return 1f - (1f - RELOGIO_MIN) * (a - PRIMEIRO) / (MAXIMO - PRIMEIRO)
    }

    /** Deslocamento em passos (-1, 0 ou 1 em x e y), girando a cada [SHIFT_EVERY_MS] enquanto o véu está lá. */
    fun shift(paradoMs: Long, inicioMs: Long): Pair<Int, Int> {
        if (alpha(paradoMs, inicioMs) == 0f) return 0 to 0
        val passos = listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)
        return passos[(((paradoMs - inicioMs) / SHIFT_EVERY_MS) % passos.size).toInt()]
    }
}
