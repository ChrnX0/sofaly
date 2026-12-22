package br.paulo.tvlauncher.alarm

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import br.paulo.tvlauncher.ActiveNetwork
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.network.VolumeLg
import java.util.Calendar

/**
 * Reinício que o próprio Sofaly decide (22/12/2026): o Wi-Fi que não volta (HistoricoRede) e o último recurso da Sofy.
 *
 * Porquê: ligar o Chromecast sempre acende a tela dele e, pelo CEC, a TV. Um conserto às 3h acendia a sala, e ela só
 * apagava pelo "desligar sozinha". Para quê: quem dorme não percebe o conserto. Como: antes de reiniciar, [reboot] anota
 * se a tela estava apagada; na volta, o BootReceiver pergunta [takeReturnToSleep] e apaga de novo (ReturnToSleep, no :ui).
 *
 * A marca vale para UMA partida: guarda o BOOT_COUNT, não a hora (sem Wi-Fi o relógio volta errado).
 */
object AutomaticReboot {
    private const val TAG = "TvLauncher.Reinicio"
    const val PREFS = "automatic_reboot"   // fora do backup: estado passageiro desta TV
    private const val KEY_BOOT = "return_to_sleep_boot"

    /** Reinicia a TV. null = o Android aceitou; senão o motivo. Fora da thread da tela (pergunta à LG pela rede). */
    fun reboot(ctx: Context): String? {
        val app = ctx.applicationContext
        val screenOn = app.getSystemService(PowerManager::class.java)?.isInteractive != false
        // Sem Wi-Fi (o caso do HistoricoRede) ou sem LG pareada, não há como saber se alguém vê a TV por outra entrada.
        val lgOn = if (!screenOn && VolumeLg.configurado(app) && ActiveNetwork.isWifi(app)) VolumeLg.naRede(app) else null
        val boot = bootCount(app)
        val back = boot > 0 && AutomaticRebootRules.returnToSleep(screenOn, lgOn, Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // commit: o aparelho reinicia logo abaixo.
        if (back) p.edit().putInt(KEY_BOOT, boot).commit() else p.edit().remove(KEY_BOOT).commit()
        Log.i(TAG, "reinício automático: tela acesa=$screenOn, LG ligada=$lgOn, voltar a dormir=$back")
        return TvOwner.reboot(app)?.also { p.edit().remove(KEY_BOOT).apply() }
    }

    /** Esta partida é a de um reinício automático que deve voltar a dormir? Lê e apaga a marca. */
    fun takeReturnToSleep(ctx: Context): Boolean {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val marked = p.getInt(KEY_BOOT, 0)
        if (marked == 0) return false
        p.edit().remove(KEY_BOOT).commit()
        return AutomaticRebootRules.isNextBoot(marked, bootCount(ctx))
    }

    private fun bootCount(ctx: Context) = Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1)
}

/** As regras, sem Android (AutomaticRebootTest). */
object AutomaticRebootRules {
    /** Tempo para a LG acender depois do Chromecast (Sala: ~28 s depois de acordar) e responder qual é a entrada. */
    const val LG_WAIT_MS = 90_000L
    /** Sem LG pareada: só o bastante para os serviços do boot subirem. */
    const val NO_LG_WAIT_MS = 15_000L
    private const val NIGHT_FROM = 22
    private const val NIGHT_TO = 8

    /**
     * Só volta a dormir quem estava dormindo. Com a LG ligada antes do reinício, alguém via a TV por outra entrada: não
     * mexe. Sem saber da LG ([lgOn] null), só de madrugada, quando acender a sala é o problema.
     */
    fun returnToSleep(screenOn: Boolean, lgOn: Boolean?, hour: Int): Boolean =
        !screenOn && (lgOn == false || (lgOn == null && (hour >= NIGHT_FROM || hour < NIGHT_TO)))

    fun isNextBoot(marked: Int, current: Int): Boolean = marked > 0 && current == marked + 1

    enum class Step { WAIT, SLEEP, GIVE_UP }

    /**
     * O que fazer agora, na volta. Desiste se alguém apertou uma tecla ou se outra tela tomou a frente (alarme, Cast). Com
     * a LG pareada, espera ela responder a entrada: apagar antes não serve, porque a LG chega depois e o AcordarComLg
     * acordaria o Chromecast de novo.
     */
    fun next(elapsedMs: Long, lgPaired: Boolean, lgAnswered: Boolean, used: Boolean, busy: Boolean, screenOn: Boolean): Step = when {
        used || !screenOn -> Step.GIVE_UP
        if (lgPaired) !lgAnswered && elapsedMs < LG_WAIT_MS else elapsedMs < NO_LG_WAIT_MS -> Step.WAIT
        busy -> Step.GIVE_UP
        else -> Step.SLEEP
    }
}
