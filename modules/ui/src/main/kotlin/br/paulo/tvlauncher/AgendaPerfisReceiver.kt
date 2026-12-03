package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.family.AgendaPerfisTv

/** O alarme da próxima troca de perfil (AgendaPerfisTv.agendar). */
class AgendaPerfisReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pronto = goAsync()
        Fundo.rodar("agenda-perfis") {
            try { AgendaPerfisTv.conferir(ctx); AgendaPerfisTv.agendar(ctx) } finally { pronto.finish() }
        }
    }
}
