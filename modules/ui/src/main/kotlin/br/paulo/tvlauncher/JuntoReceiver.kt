package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.player.JuntoRegras
import br.paulo.tvlauncher.player.ContinuarOutraTv
import br.paulo.tvlauncher.player.SessaoJunto

/** Player -> principal (não exportado; o player está em ":player"). */
class JuntoReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            JuntoRegras.ACAO_LOCAL -> SessaoJunto.doPlayer(ctx, intent)
            JuntoRegras.ACAO_ENVIAR -> ContinuarOutraTv.doPlayer(ctx, intent)
        }
    }
}
