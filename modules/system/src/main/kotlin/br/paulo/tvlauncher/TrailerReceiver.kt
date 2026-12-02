package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** O player (processo :player) avisa que abriu um trailer. Não exportado. */
class TrailerReceiver : BroadcastReceiver() {
    companion object {
        const val ACAO = "br.paulo.tvlauncher.TRAILER_ABERTO"
        fun avisar(ctx: Context, origem: String?) {
            runCatching {
                ctx.sendBroadcast(Intent(ACAO).setComponent(ComponentName(ctx, TrailerReceiver::class.java)).putExtra("origem", origem))
            }
        }
    }

    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action != ACAO) return
        VigiaTrailer.iniciar(ctx, i.getStringExtra("origem"))
    }
}
