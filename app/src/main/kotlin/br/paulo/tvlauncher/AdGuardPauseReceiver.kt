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
    companion object {
        const val ACAO = "br.paulo.tvlauncher.ADGUARD_RETOMAR"
        /** Bem abaixo dos ~60 s que o Android dá a um broadcast em segundo plano com goAsync. */
        private const val PRAZO_MS = 45_000L
    }

    /**
     * Devolve o bloqueio fora da thread principal (o teste de resolução do DnsSeguro leva até ~27 s, mais ~9 s quando ele
     * volta atrás, mais a espera da trava @Synchronized se o painel ou o Diagnóstico estiverem no meio de outro pedido).
     * O goAsync só segura o broadcast por ~60 s antes de o Android acusar ANR (revisão de 01/12/2026): o "pronto" é
     * devolvido no que vier primeiro, o fim do trabalho ou [PRAZO_MS]. O trabalho segue depois disso porque o processo
     * do launcher é a HOME e o serviço de acessibilidade, e não morre com o broadcast.
     */
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ACAO) return
        val pronto = goAsync()
        val devolvido = java.util.concurrent.atomic.AtomicBoolean(false)
        val devolver = { if (devolvido.compareAndSet(false, true)) runCatching { pronto.finish() } }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ devolver() }, PRAZO_MS)
        val app = ctx.applicationContext
        Fundo.rodar("adguard-retomar") {
            try { AdGuardTv.retomar(app) } finally { devolver() }
        }
    }
}
