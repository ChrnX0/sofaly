package br.paulo.tvlauncher.family

import android.content.Context
import android.os.SystemClock

/**
 * O contador de erros do PIN guardado em preferência ([TentativasPin]; revisão de 02/12/2026): um lugar só para ler,
 * gravar e saber o agora. Antes cada caixa de PIN (Configurações, PinTv, PinNaTela, player) lia e gravava à mão.
 *
 * Chaves: "erros", "ate" e "ultimo" (hora da TV) como sempre, mais "elapsed", "espera" e "boot" (o relógio que a data
 * não muda). Preferência sem "elapsed" = gravada por uma versão anterior: [TentativasPin.normalizar] ainda a entende.
 * [area] é o nome das preferências ("config_pin", "player_pin"), o mesmo do rastro da Sofy ([PinTrail]).
 */
object PinCounter {
    private fun prefs(ctx: Context, area: String) = ctx.getSharedPreferences(area, Context.MODE_PRIVATE)

    /** O agora nos três relógios: hora da TV, elapsedRealtime e conta de boots (0 = o sistema não informa). */
    fun now(ctx: Context): TentativasPin.Agora = TentativasPin.Agora(System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount(ctx))

    private fun bootCount(ctx: Context): Int = runCatching {
        android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 0)
    }.getOrDefault(0).coerceAtLeast(0)

    fun read(ctx: Context, area: String): TentativasPin.Estado = prefs(ctx, area).let {
        TentativasPin.Estado(it.getInt("erros", 0), it.getLong("ate", 0), it.getLong("ultimo", 0),
            it.getLong("elapsed", -1), it.getLong("espera", 0), it.getInt("boot", 0))
    }

    /** Grava (apply) e manda o rastro para a Sofy, que confere se o contador volta para trás. */
    fun write(ctx: Context, area: String, e: TentativasPin.Estado) {
        prefs(ctx, area).edit().putInt("erros", e.erros).putLong("ate", e.bloqueadoAte).putLong("ultimo", e.ultimoErro)
            .putLong("elapsed", e.elapsedErro).putLong("espera", e.esperaMs).putInt("boot", e.boot).apply()
        PinTrail.saved(ctx, area, e)
    }

    /** Quanto falta para poder tentar o PIN de novo (0 = pode já). */
    fun waitMs(ctx: Context, area: String): Long = TentativasPin.espera(read(ctx, area), now(ctx))

    /** Conferiu um PIN: grava o contador novo ([TentativasPin.conferido]) e o devolve. */
    fun checked(ctx: Context, area: String, parents: Boolean, family: Boolean): TentativasPin.Estado =
        TentativasPin.conferido(read(ctx, area), now(ctx), parents, family).also { write(ctx, area, it) }
}
