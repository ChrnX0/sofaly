package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import br.paulo.tvlauncher.observer.LeakWatch

/**
 * Diagnóstico de memória do processo :player (09/12/2026). Filmes e Séries rodam no :player, e o `EXTRAS vazamentos`
 * e o `retrato` só olhavam o processo principal: a tela presa que sobrava no :player depois de fechar Séries não tinha
 * como ser fotografada. Não exportado: só o ComandosExtras (processo principal, receiver protegido por DUMP e com a trava
 * do shell emprestado) manda o pedido para cá. A resposta vai para o logcat (tag LeakWatch.TAG), porque o broadcast
 * do adb já respondeu no processo principal.
 */
class PlayerDiagReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val o = intent.getStringExtra("o")
        val app = CrossProcessPrefs.wrap(ctx.applicationContext)   // :player: ajustes pelo dono (CrossProcessPrefs.kt), como os outros receivers daqui
        // O retrato leva alguns segundos: fora da thread da tela, e sem goAsync (o limite de um broadcast pendente é curto;
        // o :player segue vivo enquanto grava, é só alguns segundos com a TV parada).
        Fundo.rodar("player-diag") {
            val r = when (o) {
                "vazamentos" -> LeakWatch.relatorio()
                "retrato" -> LeakWatch.retrato(app, "heap-player")
                else -> "pedido desconhecido: $o"
            }
            Log.i(LeakWatch.TAG, ":player $o: $r")
        }
    }
}
