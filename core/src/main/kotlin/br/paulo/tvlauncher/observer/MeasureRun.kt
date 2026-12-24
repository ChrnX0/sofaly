package br.paulo.tvlauncher.observer

/**
 * Marca de "medida em andamento", com prazo (23/12/2026).
 *
 * Porquê: medir a HOME na Sala (trocas de mundo em rajada) enchia a Sofy de alarmes de lentidão que ninguém viveu: 27 num dia
 * viraram "fora do normal", abriram um conserto e poderiam reiniciar o launcher. Para quê: a medida não vira defeito da casa.
 * Como: a rodada de quadros que encosta na marca ([touches]) fica no registro (RoundLog, "measuring") e não vira SLOW_HOME nem
 * lição de lentidão, nem rebaixa o movimento da HOME. Só isso: queda, travamento, falta de memória, internet e tela refeita continuam contando.
 * Marcar: `EXTRAS --es o measuring --ei minutos N` (1 a [MAX_MINUTES]; 0 encerra); ler: sem `minutos`. Com o shell emprestado
 * ligado o adb recusa (RegrasEmprestimo); use a ferramenta `measuring` do MCP. Parente do mudo de teste (TestMute).
 */
object MeasureRun {
    /** Teto curto: uma medida leva minutos, e marca esquecida esconderia lentidão de verdade. */
    const val MAX_MINUTES = 60
    private const val MAX_MS = MAX_MINUTES * 60_000L

    /** De quando a quando a medida vale (relógio de parede). */
    data class Span(val from: Long, val until: Long)

    /** A marca de [minutes] a partir de [nowMs]; 0 encerra agora a [current] (as rodadas de antes seguem marcadas). */
    fun mark(current: Span?, nowMs: Long, minutes: Int): Span? = when {
        minutes > 0 -> Span(nowMs, nowMs + minutes.coerceAtMost(MAX_MINUTES) * 60_000L)
        current == null || !active(current, nowMs) -> current
        else -> current.copy(until = nowMs)
    }

    /** Vale em [nowMs]? Marca longa demais ou começada "no futuro" (o relógio pula no boot) não vale. */
    fun active(s: Span?, nowMs: Long): Boolean = valid(s) && s != null && nowMs >= s.from && nowMs < s.until

    /** A rodada de quadros de [startMs] a [endMs] teve algum pedaço dentro da medida? */
    fun touches(s: Span?, startMs: Long, endMs: Long): Boolean = valid(s) && s != null && startMs < s.until && endMs >= s.from

    private fun valid(s: Span?): Boolean = s != null && s.until > s.from && s.until - s.from <= MAX_MS
}
