package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.family.ModoHospede

/** O alarme da hora da saída (ModoHospede.agendar). */
class HospedeReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ModoHospede.ACAO_SAIDA || !ModoHospede.ativo(ctx)) return
        // Sem goAsync: a limpeza total pode levar minutos (até 30 s por app) e passava do prazo de 60 s do broadcast
        // (ANR). O processo do launcher fica vivo pelo serviço de acessibilidade, então a thread termina o trabalho.
        val app = ctx.applicationContext
        Fundo.rodar("hospede-saida") { ModoHospede.encerrarEstadia(app) }
    }
}
