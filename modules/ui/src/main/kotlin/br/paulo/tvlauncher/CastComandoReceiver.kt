package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.cast.CastDevice
import br.paulo.tvlauncher.network.CastAgora

/**
 * Entrada, no processo `:player`, dos pedidos de transmitir que vêm do painel (processo principal). Só do próprio app
 * (não exportado, broadcast explícito). Responde pelo resultado do broadcast ordenado: texto JSON de [CastAgora].
 * Ações: CONSULTA (o que toca), ENVIAR (host, porta, id, nome do aparelho), PARAR.
 */
class CastComandoReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val app = CrossProcessPrefs.wrap(c)   // :player: ajustes pelo dono (CrossProcessPrefs.kt), como o OuvirComandoReceiver
        val r = runCatching {
            when (i.action) {
                ACAO_CONSULTA -> CastAgora.consulta()
                ACAO_PARAR -> CastAgora.parar(app)
                ACAO_ESTADO -> CastAgora.estado()
                ACAO_ENVIAR -> {
                    val host = i.getStringExtra("host").orEmpty(); val porta = i.getIntExtra("porta", 0)
                    if (host.isEmpty() || porta !in 1..65535) """{"erro":"destino"}"""
                    else CastAgora.enviar(app, CastDevice(i.getStringExtra("id").orEmpty(), i.getStringExtra("nome").orEmpty(),
                        i.getStringExtra("modelo"), host, porta, null))
                }
                else -> null
            }
        }.getOrNull()
        if (isOrderedBroadcast && r != null) resultData = r
    }

    companion object {
        const val ACAO_CONSULTA = "br.paulo.tvlauncher.CAST_CONSULTA"
        const val ACAO_ENVIAR = "br.paulo.tvlauncher.CAST_ENVIAR"
        const val ACAO_PARAR = "br.paulo.tvlauncher.CAST_PARAR"
        const val ACAO_ESTADO = "br.paulo.tvlauncher.CAST_ESTADO"
    }
}
