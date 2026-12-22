package br.paulo.tvlauncher.alarm

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvIdle
import br.paulo.tvlauncher.alarm.AutomaticRebootRules.Step
import br.paulo.tvlauncher.network.VolumeLg
import br.paulo.tvlauncher.privilege.SaudeAcesso

/**
 * Depois de um reinício automático com a tela apagada ([AutomaticReboot]), apaga de novo o Chromecast e a LG que ele
 * acendeu. Chamado pelo BootReceiver depois que os serviços (painel, túnel, shell) já foram ligados: só a tela apaga.
 */
object ReturnToSleep {
    private const val TAG = "TvLauncher.Reinicio"
    private const val EVERY_MS = 3_000L

    /** [keyAt]: a hora da última tecla lida quando o boot começou; se mudou, alguém está usando. */
    fun start(ctx: Context, keyAt: Long) {
        val app = ctx.applicationContext
        val since = SystemClock.elapsedRealtime()
        Fundo.rodar("voltar-a-dormir") {
            // Só espera a LG que pode ser desligada junto; sem isso, apaga só o Chromecast.
            val paired = VolumeLg.configurado(app) && VolumeLg.desligarJunto(app)
            while (true) {
                val answered = paired && VolumeLg.naRede(app) && VolumeLg.entrada(app) != null
                val step = AutomaticRebootRules.next(SystemClock.elapsedRealtime() - since, paired, answered,
                    used = TvIdle.lastKeyAt != keyAt, busy = !SaudeAcesso.naHome(app) || playing(app), screenOn = Desligamento.telaAcesa(app))
                if (step == Step.WAIT) { Thread.sleep(EVERY_MS); continue }
                Log.i(TAG, "depois do reinício automático: $step (LG respondeu=$answered)")
                if (step == Step.SLEEP) Handler(Looper.getMainLooper()).post { Desligamento.desligarTudo(app) }
                break
            }
        }
    }

    private fun playing(app: Context) = app.getSystemService(AudioManager::class.java)?.isMusicActive == true
}
