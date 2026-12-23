package br.paulo.tvlauncher.observer

import android.content.Context

/** Onde fica a marca da medida em andamento ([MeasureRun]): só esta TV (fora do backup), lida no fim de cada rodada de quadros. */
object MeasureRunMark {
    private const val PREFS = "measure_run"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun span(ctx: Context): MeasureRun.Span? = prefs(ctx).let { p ->
        if (p.contains("until")) MeasureRun.Span(p.getLong("from", 0L), p.getLong("until", 0L)) else null
    }

    fun touches(ctx: Context, startMs: Long, endMs: Long): Boolean = MeasureRun.touches(span(ctx), startMs, endMs)

    /** Marca por [minutes] minutos (0 encerra). */
    fun set(ctx: Context, minutes: Int, nowMs: Long = System.currentTimeMillis()) {
        val s = MeasureRun.mark(span(ctx), nowMs, minutes) ?: return
        prefs(ctx).edit().putLong("from", s.from).putLong("until", s.until).apply()
    }

    fun describe(ctx: Context, nowMs: Long = System.currentTimeMillis()): String {
        val s = span(ctx)
        return if (s != null && MeasureRun.active(s, nowMs))
            "medida em andamento até ${java.time.Instant.ofEpochMilli(s.until)}, faltam ${(s.until - nowMs + 59_999) / 60_000} min " +
                "(só os alertas de lentidão esperam; quedas, travamentos e memória continuam contando)"
        else "sem medida em andamento (os alertas de lentidão valem)"
    }
}
