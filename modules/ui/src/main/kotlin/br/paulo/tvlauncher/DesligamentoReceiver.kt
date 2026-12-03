package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.alarm.SonoSuave
import br.paulo.tvlauncher.alarm.Desligamento

/** Recebe os dois alarmes do [Desligamento]. Não exportado: só o próprio app (via AlarmManager) o chama. */
class DesligamentoReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        // Desmarcado entre o agendamento e agora (ou trocado por outro horário): ignora o alarme velho.
        val marcado = ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).getLong(Desligamento.CHAVE, 0)
        if (marcado == 0L) return
        if (intent.action == Desligamento.ACAO_DESLIGAR && marcado - System.currentTimeMillis() > 30_000) return
        when (intent.action) {
            Desligamento.ACAO_AVISO -> if (Desligamento.telaAcesa(ctx))
                TvNotice.quick(ctx, ctx.getString(R.string.dl_um_minuto), ctx.getString(R.string.dl_para_nao, ctx.getString(R.string.lbl_nao_desligar)), 20)
            Desligamento.ACAO_SUAVE -> if (Desligamento.telaAcesa(ctx)) SonoSuave.comecar(ctx, marcado)
            Desligamento.ACAO_DESLIGAR -> {
                ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).edit().remove(Desligamento.CHAVE).apply()
                Desligamento.desligarTudo(ctx)   // LG primeiro (pela rede), depois o Chromecast
            }
        }
    }
}
