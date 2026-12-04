package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.network.CastToTv

/**
 * Entrada, no processo PRINCIPAL, do "pare a sua transmissão" que o `:player` manda quando começa uma transmissão nova.
 * Porquê: a transmissão do painel (arquivo) mora no principal e a do "que toca agora" mora no `:player`, cada uma com o seu
 * [CastToTv]; sem este aviso duas ficavam ativas ao mesmo tempo e uma não podia mais ser parada pela outra tela.
 * Só do próprio app (não exportado, broadcast explícito). Liga com: [br.paulo.tvlauncher.network.CastOutroProcesso] (quem manda).
 */
class CastPrincipalReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == ACAO_PARAR) runCatching { CastToTv.parar() }
    }

    companion object { const val ACAO_PARAR = "br.paulo.tvlauncher.CAST_PARAR_PRINCIPAL" }
}
