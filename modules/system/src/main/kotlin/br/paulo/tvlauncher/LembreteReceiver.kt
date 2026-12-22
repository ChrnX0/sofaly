package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** Alarme dos lembretes e o pedido de varredura vindo do ":player". Não exportado. */
class LembreteReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val r = goAsync()
        Fundo.rodar("lembrete") {
            try {
                when (intent.action) {
                    LembretesTv.ACAO_AVISAR -> LembretesTv.avisar(app)
                    LembretesTv.ACAO_VARRER -> LembretesTv.varrer(app)
                }
            } catch (e: Exception) {
                Log.w("TvLauncher.Lembrete", "falhou: ${e.safeSummary()}")
            } finally { r.finish() }
        }
    }
}
