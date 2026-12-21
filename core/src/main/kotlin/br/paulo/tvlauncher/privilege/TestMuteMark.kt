package br.paulo.tvlauncher.privilege

import android.content.Context

/** Onde fica a marca do mudo de teste ([TestMute]): só esta TV (fora do backup), lida pela autocura do guardião. */
object TestMuteMark {
    private const val PREFS = "test_mute"
    private const val UNTIL = "until"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun until(ctx: Context): Long = prefs(ctx).getLong(UNTIL, 0L)

    fun active(ctx: Context, nowMs: Long = System.currentTimeMillis()): Boolean = TestMute.active(until(ctx), nowMs)

    /** Marca por [minutes] minutos (0 tira). Devolve o fim gravado, ou null quando tirou. */
    fun set(ctx: Context, minutes: Int, nowMs: Long = System.currentTimeMillis()): Long? {
        val fim = TestMute.until(nowMs, minutes)
        prefs(ctx).edit().apply { if (fim == null) remove(UNTIL) else putLong(UNTIL, fim) }.apply()
        return fim
    }

    /** Resposta do adb: "ativo até <ISO>, faltam N min" ou "desligado". */
    fun describe(ctx: Context, nowMs: Long = System.currentTimeMillis()): String {
        val fim = until(ctx)
        return if (TestMute.active(fim, nowMs))
            "ativo até ${java.time.Instant.ofEpochMilli(fim)}, faltam ${(fim - nowMs + 59_999) / 60_000} min " +
                "(a autocura não mexe no PLAY_AUDIO enquanto isso)"
        else "desligado (a autocura devolve PLAY_AUDIO a allow)"
    }
}
