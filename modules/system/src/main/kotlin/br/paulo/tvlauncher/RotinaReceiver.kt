package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Recebe o alarme da rotina (não exportado: só o PendingIntent do próprio launcher chega aqui). */
class RotinaReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Rotinas.rodar(ctx.applicationContext, intent.getIntExtra(Rotinas.EXTRA_ID, 0), peloAlarme = true)
    }
}
