package br.paulo.tvlauncher.alarm

import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * A tela do alarme (ou do fim do timer) está tocando agora neste processo? Quem abre uma tela sozinho, em segundo plano
 * (rotina "ligar e abrir o app do jornal", lembrete da grade), não pode passar por cima dela: o Android trata a
 * abertura como "a pessoa saiu" (onUserLeaveHint) e a tela do alarme ia para a soneca, calando o despertador por
 * 10 min sem ninguém ter apertado nada (caça 03/12/2026). Com o alarme tocando, a tela pedida espera numa fila e abre
 * logo depois que a pessoa parar o alarme (a mesma ideia da fila de toques da AlarmeTocandoActivity).
 */
object RingingAlarm {
    private const val TAG = "TvLauncher.Alarme"

    /** A tela do alarme começou a tocar e ainda não fechou. Quem liga e desliga: AlarmeTocandoActivity. */
    @Volatile var active = false

    private val waiting = ArrayList<Intent>()

    /**
     * Abre [intent] já, ou, com o alarme tocando, guarda para depois. Devolve true se guardou. [intent] precisa ser
     * abrível de fora de uma tela (FLAG_ACTIVITY_NEW_TASK).
     */
    fun startOrQueue(ctx: Context, intent: Intent): Boolean {
        if (queue(intent)) { Log.i(TAG, "alarme tocando: ${intent.component?.shortClassName ?: intent.`package`} abre depois"); return true }
        ctx.startActivity(intent)
        return false
    }

    /** Guarda [intent] se o alarme está tocando (true) ou não faz nada (false). */
    fun queue(intent: Intent): Boolean = synchronized(waiting) {
        if (!active) return false
        waiting.add(Intent(intent))
        true
    }

    /** A tela do alarme fechou de vez: devolve o que esperava (para ela abrir) e esvazia a fila. */
    fun release(): List<Intent> = synchronized(waiting) {
        active = false
        val l = ArrayList(waiting)
        waiting.clear()
        l
    }
}
