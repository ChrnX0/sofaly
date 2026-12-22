package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.paulo.tvlauncher.family.CuidarDeLongeTv

/** O alarme do Cuidar de longe (não exportado: só o PendingIntent do próprio launcher chega). */
class CuidarReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val fim = goAsync()   // o envio é rede: segura o processo (e o despertar do alarme) até acabar; transmissão de fundo tem até 60 s
        // Solta o broadcast no máximo em 50 s (depuração 18/11/2026: vários avisos seguidos passavam de 60 s = ANR). O
        // trabalho continua na thread de fundo; o launcher é a HOME com acessibilidade, o processo fica de pé.
        val solto = java.util.concurrent.atomic.AtomicBoolean(false)
        val soltar = { if (solto.compareAndSet(false, true)) fim.finish() }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ soltar() }, 50_000L)
        Fundo.rodar("cuidar-alarme") {
            try { CuidarDeLongeTv.rodar(app) } catch (e: Exception) { Log.w("TvLauncher.Cuidar", "rodar: ${e.safeSummary()}") } finally { soltar() }
        }
    }
}
