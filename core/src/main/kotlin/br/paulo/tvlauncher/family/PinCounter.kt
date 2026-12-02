package br.paulo.tvlauncher.family

import android.content.Context
import android.os.SystemClock

/**
 * O contador de erros do PIN guardado em preferência ([TentativasPin]; revisão de 02/12/2026): um lugar só para ler,
 * gravar e saber o agora. Antes cada caixa de PIN (Configurações, PinTv, PinNaTela, player) lia e gravava à mão.
 *
 * Chaves: "erros", "ate" e "ultimo" (hora da TV) como sempre, mais "elapsed", "espera" e "boot" (o relógio que a data
 * não muda) e "visto"/"visto_elapsed" (a última leitura, de onde se mede o tempo desligada). Preferência sem "elapsed"
 * = gravada por uma versão anterior (só hora da TV); "elapsed" negativo sem "visto_elapsed" também (a revisão anterior
 * regravava esse estado como lido). A primeira leitura converte e grava ([current]).
 * [area] é o nome das preferências ("config_pin", "player_pin"), o mesmo do rastro da Sofy ([PinTrail]).
 */
object PinCounter {
    private fun prefs(ctx: Context, area: String) = ctx.getSharedPreferences(area, Context.MODE_PRIVATE)

    /** O agora nos três relógios: hora da TV, elapsedRealtime e conta de boots (0 = o sistema não informa). */
    fun now(ctx: Context): TentativasPin.Agora = TentativasPin.Agora(System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount(ctx))

    private fun bootCount(ctx: Context): Int = runCatching {
        android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 0)
    }.getOrDefault(0).coerceAtLeast(0)

    /** O contador como está gravado (sem normalizar). */
    fun read(ctx: Context, area: String): TentativasPin.Estado = prefs(ctx, area).let {
        val novo = it.contains("visto_elapsed")
        val elapsed = if (!it.contains("elapsed")) TentativasPin.SEM_ELAPSED
            else it.getLong("elapsed", 0).let { v -> if (v < 0 && !novo) TentativasPin.SEM_ELAPSED else v }
        val ultimo = it.getLong("ultimo", 0)
        TentativasPin.Estado(it.getInt("erros", 0), it.getLong("ate", 0), ultimo, elapsed, it.getLong("espera", 0),
            it.getInt("boot", 0), it.getLong("visto", ultimo),
            it.getLong("visto_elapsed", if (elapsed == TentativasPin.SEM_ELAPSED) 0L else elapsed))
    }

    /** Só grava (apply), sem rastro: a normalização de uma leitura não é erro nem acerto. */
    private fun store(ctx: Context, area: String, e: TentativasPin.Estado) {
        prefs(ctx, area).edit().putInt("erros", e.erros).putLong("ate", e.bloqueadoAte).putLong("ultimo", e.ultimoErro)
            .putLong("elapsed", e.elapsedErro).putLong("espera", e.esperaMs).putInt("boot", e.boot)
            .putLong("visto", e.vistoParede).putLong("visto_elapsed", e.vistoElapsed).apply()
    }

    /** Grava (apply) e manda o rastro para a Sofy, que confere se o contador volta para trás. */
    fun write(ctx: Context, area: String, e: TentativasPin.Estado) {
        store(ctx, area, e)
        PinTrail.saved(ctx, area, e)
    }

    /**
     * O contador de agora ([TentativasPin.normalizar]), gravado de volta quando mudou (revisão de 02/12/2026): o estado
     * de uma versão anterior vira o formato novo na primeira leitura, e depois de reiniciar a TV o tempo desligada e a
     * espera que recomeça ficam guardados (antes a normalização valia só na memória e o reinício seguinte recomeçava do
     * zero). Sem rastro para a Sofy. Quando só a última vez visto mudou (a leitura comum, mesmo boot), grava só
     * "visto"/"visto_elapsed": regravar erros e espera a cada leitura, no `:player` ou no `:browser` com uma cópia
     * velha, podia pôr um número de erros antigo por cima de um erro recém-gravado (o padrão do #936). O estado inteiro
     * só vai na conversão do formato antigo, no reinício (espera e tempo desligada) e no esquecimento.
     */
    fun current(ctx: Context, area: String, agora: TentativasPin.Agora = now(ctx)): TentativasPin.Estado {
        val lido = read(ctx, area)
        val novo = TentativasPin.aGravar(lido, agora) ?: return lido
        if (TentativasPin.soVisto(lido, novo)) {
            prefs(ctx, area).edit().putLong("visto", novo.vistoParede).putLong("visto_elapsed", novo.vistoElapsed).apply()
        } else store(ctx, area, novo)
        return novo
    }

    /** Quanto falta para poder tentar o PIN de novo (0 = pode já). */
    fun waitMs(ctx: Context, area: String): Long = now(ctx).let { TentativasPin.espera(current(ctx, area, it), it) }

    /**
     * Conferiu um PIN: grava o contador novo ([TentativasPin.conferido]) e o devolve. O PIN da família (sem o dos pais)
     * deixa o contador como está: não grava nem manda rastro (antes regravava o mesmo número de erros e a Sofy via um
     * "pin_wrong" repetido como contador voltando para trás).
     */
    fun checked(ctx: Context, area: String, parents: Boolean, family: Boolean): TentativasPin.Estado {
        val agora = now(ctx)
        val atual = current(ctx, area, agora)
        if (family && !parents) return atual
        return TentativasPin.conferido(atual, agora, parents, family).also { write(ctx, area, it) }
    }
}
