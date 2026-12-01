package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Recebe o "tocando/pausado" do player (processo :player) no processo principal. Não exportado. */
class GatilhoReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action != Gatilhos.ACAO_MIDIA) return
        if (i.getBooleanExtra("acabou", false)) Gatilhos.disparar(ctx, Gatilhos.Evento.FILME_ACABOU)
        else Gatilhos.midia(ctx, i.getBooleanExtra("tocando", false))
    }
}
