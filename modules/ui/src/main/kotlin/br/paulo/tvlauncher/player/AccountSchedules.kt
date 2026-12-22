package br.paulo.tvlauncher.player

import android.content.Context
import br.paulo.tvlauncher.LembretesTv

/** Quantos agendamentos (lembretes e gravações) somem se a [conta] for apagada. Lê disco: fora da thread da tela. */
fun schedulesLostWith(ctx: Context, conta: String): Int {
    val canais by lazy { PlayerCarga.canaisDoCache(ctx) }
    return LembretesTv.perdidosCom(ctx, conta) { canais } + Gravacoes.perdidasCom(ctx, conta) { canais }
}
