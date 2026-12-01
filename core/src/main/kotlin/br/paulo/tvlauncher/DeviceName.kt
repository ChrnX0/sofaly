package br.paulo.tvlauncher

import android.content.Context
import android.provider.Settings

/**
 * O nome da TV nas configurações do Android (Settings.Global "device_name", ex.: "Sala"). Enxugamento da G (01/12/2026):
 * eram 15 leituras espalhadas, umas com try, outras sem, umas aceitando nome em branco.
 */
object DeviceName {
    /** O nome, ou null se não houver (ou vier em branco, ou a leitura falhar). */
    fun of(ctx: Context): String? =
        runCatching { Settings.Global.getString(ctx.contentResolver, "device_name") }.getOrNull()?.trim()?.ifEmpty { null }

    /** O nome, ou [fallback]. */
    fun or(ctx: Context, fallback: String): String = of(ctx) ?: fallback
}
