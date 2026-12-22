package br.paulo.tvlauncher.observer

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import br.paulo.tvlauncher.logFailure

/**
 * Há uma tela na ponta do cabo HDMI? (#714, 22/12/2026) É a CONEXÃO, não a energia da TV: na Sala a LG em standby derruba o
 * sinal, mas outra TV ou um receiver no meio podem manter.
 *
 * Fonte: a saída de som HDMI, que o Android cria ao conectar e tira ao desconectar. O aviso guardado ACTION_HDMI_AUDIO_PLUG,
 * usado antes, só existe depois da primeira conexão desde que o aparelho ligou: a Sala reiniciou de madrugada com a LG em
 * standby e os dois alarmes daquela noite saíram com null, justamente no caso que o campo devia mostrar.
 *
 * TV com Android embutido não tem essa saída nunca, e lá "sem HDMI" não quer dizer tela desligada: por isso o não só vale
 * num aparelho que já teve HDMI alguma vez ([seen]). Antes disso a resposta é "não sei", com o motivo em [Reading.why].
 */
object HdmiLink {
    private const val PREFS = "hdmi_link"
    private const val SEEN = "seen"

    /** [on] null = não sei; [why] diz de onde veio a resposta ou por que não há uma. */
    data class Reading(val on: Boolean?, val why: String) {
        /** Certeza de que não há tela: só aí uma medida de quadros é descartada ("não sei" conta como tela ligada). */
        val noScreen: Boolean get() = on == false
    }

    fun judge(present: Boolean, seen: Boolean): Reading = when {
        present -> Reading(true, "hdmi_output")
        seen -> Reading(false, "no_hdmi_output")
        else -> Reading(null, "never_seen")
    }

    fun read(ctx: Context): Reading = runCatching {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return Reading(null, "no_audio_service")
        val present = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any(::isHdmi)
        if (present) markSeen(ctx)
        judge(present, prefs(ctx).getBoolean(SEEN, false))
    }.logFailure("TvLauncher.Observer", "hdmi_on").getOrElse { Reading(null, "error:${it.javaClass.simpleName}") }

    /** Só a saída para a tela: HDMI_ARC/EARC é o som que uma TV manda para o receiver, e não diz nada do painel dela. */
    fun isHdmi(d: AudioDeviceInfo): Boolean = d.type == AudioDeviceInfo.TYPE_HDMI

    /** Este aparelho tem saída HDMI (chamado também quando ela aparece, AudioSyncTv.watch). */
    fun markSeen(ctx: Context) {
        val p = prefs(ctx)
        if (!p.getBoolean(SEEN, false)) p.edit().putBoolean(SEEN, true).apply()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
