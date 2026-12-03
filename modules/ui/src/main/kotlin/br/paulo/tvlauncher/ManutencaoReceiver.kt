package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.observer.ManutencaoNoturna

/** Recebe o alarme da manutenção (não exportado: só o PendingIntent do próprio launcher chega aqui). */
class ManutencaoReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = ManutencaoNoturna.aoTocar(ctx)
}
