package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.safeSummary
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.CastComandoReceiver
import br.paulo.tvlauncher.CastPrincipalReceiver
import br.paulo.tvlauncher.CastServico

/**
 * Uma transmissão só por TV de origem, mesmo com dois processos (04/12/2026).
 * Porquê: o painel (arquivos) transmite no processo principal; o "que toca agora" e o menu do player transmitem no `:player`
 * (o endereço do canal, com usuário e senha, não pode sair de lá). Cada processo tem o seu [CastToTv]: duas transmissões
 * podiam estar ativas ao mesmo tempo, uma sem como ser parada pela outra tela.
 * Para quê: quem começa uma transmissão para a do outro processo; "Parar" e "estado" valem para as duas.
 * Como: [pararOutro] (chamado por [CastToTv.enviar]) manda um broadcast explícito ao outro processo. Do `:player` vai ao
 * [CastPrincipalReceiver]; do principal vai ao [CastComandoReceiver] só se o `:player` já está vivo (não sobe o processo à toa).
 * Liga com: [CastToTv], PanelCast (parar e estado das duas), [CastServico].
 */
object CastOutroProcesso {
    fun playerVivo(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(ActivityManager::class.java)?.runningAppProcesses.orEmpty().any { it.processName == ctx.packageName + ":player" }
    }.getOrDefault(false)

    /** A intenção que pede ao OUTRO processo para parar a transmissão dele, ou null se não há outro para avisar. */
    fun pedidoParaOutro(ctx: Context): Intent? {
        val app = ctx.applicationContext
        return when {
            CastServico.noPlayer() -> Intent(CastPrincipalReceiver.ACAO_PARAR).setClassName(app.packageName, CastPrincipalReceiver::class.java.name)
            playerVivo(app) -> Intent(CastComandoReceiver.ACAO_PARAR).setClassName(app.packageName, CastComandoReceiver::class.java.name)
            else -> null
        }
    }

    fun pararOutro(ctx: Context) {
        runCatching { pedidoParaOutro(ctx)?.let { ctx.applicationContext.sendBroadcast(it) } }
            .onFailure { android.util.Log.w("TvLauncher.Cast", "pararOutro: ${it.safeSummary()}") }
    }
}
