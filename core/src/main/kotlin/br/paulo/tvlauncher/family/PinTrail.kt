package br.paulo.tvlauncher.family

import android.content.Context
import br.paulo.tvlauncher.observer.SofyBus
import br.paulo.tvlauncher.observer.SofyBusTv

/**
 * O rastro dos erros de PIN para a Sofy (lição da caça, 02/12/2026; defeito #936). O :browser gravava o contador
 * "config_pin" com a cópia dele e o processo principal regravava por cima: o bloqueio zerava e dava para tentar o PIN
 * dos pais sem fim. Quem achou foi uma pessoa lendo o código.
 *
 * Para quê: cada erro e cada acerto vão ao barramento ([SofyBusTv], arquivo com trava, igual para todos os processos)
 * com a ÁREA (o nome das preferências do contador) e o número de erros seguidos. A Sofy confere depois
 * ([br.paulo.tvlauncher.observer.SofyLessons.pinWentBack]): erro novo com número menor ou igual ao anterior, sem acerto
 * no meio, é o contador voltando para trás. Só número e área; nunca o PIN.
 */
object PinTrail {
    fun wrong(ctx: Context, area: String, e: TentativasPin.Estado) =
        SofyBusTv.emit(ctx, SofyBus.Source.SOFY, "pin_wrong", ok = true, detail = "$area:${e.erros}")

    /** Depois de gravar o contador: zero = acertou; senão, mais um erro. */
    fun saved(ctx: Context, area: String, e: TentativasPin.Estado) = if (e.erros == 0) ok(ctx, area) else wrong(ctx, area, e)

    fun ok(ctx: Context, area: String) = SofyBusTv.emit(ctx, SofyBus.Source.SOFY, "pin_ok", ok = true, detail = area)
}
