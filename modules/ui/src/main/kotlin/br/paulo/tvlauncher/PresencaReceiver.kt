package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.network.Presenca

/** Alarme periódico da [Presenca]. Não exportado. */
class PresencaReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val r = goAsync()
        val app = ctx.applicationContext
        Fundo.rodar("presenca") { try { Presenca.conferir(app) } catch (_: Exception) {} finally { r.finish() } } // conferência de presença é periódica; a próxima rodada tenta de novo
    }
}
