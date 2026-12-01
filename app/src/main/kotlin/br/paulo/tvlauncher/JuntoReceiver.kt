package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Player -> principal (não exportado; o player está em ":player"). */
class JuntoReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            SessaoJunto.ACAO_LOCAL -> SessaoJunto.doPlayer(ctx, intent)
            ContinuarOutraTv.ACAO_ENVIAR -> ContinuarOutraTv.doPlayer(ctx, intent)
        }
    }
}
