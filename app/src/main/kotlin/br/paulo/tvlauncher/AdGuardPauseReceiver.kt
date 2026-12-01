package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.network.AdGuardTv

/**
 * O alarme do fim da pausa de 5 minutos do AdGuard DNS (AdGuardTv.pausar). Porquê um receiver: a pausa tem de acabar
 * sozinha mesmo com a TV parada na HOME ou num app. Não exportado: só o nosso PendingIntent chega aqui.
 */
class AdGuardPauseReceiver : BroadcastReceiver() {
    companion object { const val ACAO = "br.paulo.tvlauncher.ADGUARD_RETOMAR" }

    /** Devolve o bloqueio fora da thread principal (o teste de resolução do DnsSeguro leva até ~27 s, mais ~9 s quando ele volta atrás). */
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ACAO) return
        val pronto = goAsync()
        val app = ctx.applicationContext
        Fundo.rodar("adguard-retomar") {
            try { AdGuardTv.retomar(app) } finally { pronto.finish() }
        }
    }
}
