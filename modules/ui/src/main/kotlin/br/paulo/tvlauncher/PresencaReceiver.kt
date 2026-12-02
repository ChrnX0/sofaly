package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Alarme periódico da [Presenca]. Não exportado. */
class PresencaReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val r = goAsync()
        val app = ctx.applicationContext
        Fundo.rodar("presenca") { try { Presenca.conferir(app) } catch (_: Exception) {} finally { r.finish() } }
    }
}
