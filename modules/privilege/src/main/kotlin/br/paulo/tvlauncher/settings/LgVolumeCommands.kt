package br.paulo.tvlauncher.settings

import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.network.AcordarComLg
import br.paulo.tvlauncher.network.LgNetcast
import br.paulo.tvlauncher.network.VolumeLg

/**
 * Os comandos de adb do EXTRAS do volume da LG pela rede (`lg_*`, ideia 49; antes no `when` do [ComandosExtras.tratar],
 * fase 5 da refatoração G). Demoram (rede): o adb espera a resposta. Mesmas palavras e respostas de antes.
 */
internal object LgVolumeCommands {
    /** A resposta do comando [o], ou null quando não é um destes (o [ComandosExtras] segue para o próximo grupo). */
    fun handle(ctx: Context, i: Intent, o: String?): String? = when (o) {
        "lg_procurar" -> VolumeLg.procurar(i.getStringExtra("ip") ?: "").joinToString("\n") { (ip, m) -> "$ip ${m.nome} ${m.modelo}" }
            .ifEmpty { "nenhuma LG respondeu (ligada? mesmo /24?)" }
        "lg_pedir_codigo" -> VolumeLg.pedirCodigo(i.getStringExtra("ip") ?: "")
        "lg_parear" -> VolumeLg.parear(ctx, i.getStringExtra("ip") ?: "", i.getStringExtra("codigo") ?: "")
        "lg_estado" -> VolumeLg.estado(ctx)
        "lg_alarme" -> if (i.hasExtra("ligado")) { VolumeLg.definirAlarme(ctx, i.getBooleanExtra("ligado", false)); "alarme_lg=${VolumeLg.alarmeLigado(ctx)}" }
            else "alarme_lg=${VolumeLg.alarmeLigado(ctx)} (mude com --ez ligado true|false)"
        "lg_desligar" -> if (i.hasExtra("ligado")) { VolumeLg.definirDesligarJunto(ctx, i.getBooleanExtra("ligado", true)); "desligar_lg=${VolumeLg.desligarJunto(ctx)}" }
            else "desligar_lg=${VolumeLg.desligarJunto(ctx)} (mude com --ez ligado true|false)"
        "lg_acordar" -> if (i.hasExtra("entrada")) {
                val e = i.getStringExtra("entrada").orEmpty().trim()
                if (Regex("HDMI[0-9]", RegexOption.IGNORE_CASE).matches(e)) { VolumeLg.aprenderEntrada(ctx, e.uppercase()); "entrada do Chromecast = ${e.uppercase()}" }
                else "entrada: HDMI1, HDMI2..."
            } else if (i.hasExtra("ligado")) { VolumeLg.definirAcordarJunto(ctx, i.getBooleanExtra("ligado", true)); "acordar_com_lg=${VolumeLg.acordarJunto(ctx)}" }
            else "acordar_com_lg=${VolumeLg.acordarJunto(ctx)}; ${AcordarComLg.estado(ctx)}"
        "lg_esquecer" -> { VolumeLg.esquecer(ctx); "esquecida" }
        "lg_tecla" -> when (i.getStringExtra("tecla")) {
            "subir" -> LgNetcast.TECLA_SUBIR; "descer" -> LgNetcast.TECLA_DESCER; "mudo" -> LgNetcast.TECLA_MUDO; else -> null
        }?.let { if (VolumeLg.tecla(ctx, it, i.getIntExtra("vezes", 1))) "ok" else "a LG não aceitou (pareada? ligada?)" }
            ?: "tecla: subir, descer ou mudo"
        else -> null
    }
}
