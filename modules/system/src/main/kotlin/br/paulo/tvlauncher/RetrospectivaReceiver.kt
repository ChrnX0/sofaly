package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** Domingo às 20h: monta a retrospectiva e agenda a próxima. Não exportado. */
class RetrospectivaReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val r = goAsync(); val app = ctx.applicationContext
        Retrospectiva.tocou(app)
        Fundo.rodar("retrospectiva") {
            try { Retrospectiva.montar(app) } catch (e: Exception) { Log.w("TvLauncher.Retro", "falhou: ${e.safeSummary()}") }
            finally { Retrospectiva.agendar(app); r.finish() }
        }
    }
}
