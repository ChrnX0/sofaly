package br.paulo.tvlauncher.privilege

import android.content.Context
import android.content.pm.PackageManager
import br.paulo.tvlauncher.TvShell

/**
 * Liga o app Shizuku OFICIAL pelo nosso próprio shell (Play completa, 07/12/2026, riscos-play-completo.md item 10).
 *
 * Porquê: na Play o launcher não empresta o próprio shell (servidor embutido, LEND_POWERS), mas o Shizuku oficial está
 * na Play e já é o jeito de outros apps pedirem o shell. Falta só ligá-lo: sem computador, o Shizuku numa TV só sobe por
 * adb. O Sofaly já tem o adb próprio (pareado pela pessoa), então roda o mesmo script que o Shizuku mostra para o
 * computador: `sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh`. Quem decide o que cada app recebe é o
 * Shizuku (a pessoa autoriza lá); o Sofaly só dá a partida, depois do PIN, e não empresta nada por conta própria.
 *
 * O script só existe depois que a pessoa abriu o app Shizuku uma vez ([Resultado.SEM_SCRIPT]). Não verificado numa TV.
 */
object OfficialShizuku {
    const val SCRIPT = "/sdcard/Android/data/${RegrasEmprestimo.PACOTE_SHIZUKU_OFICIAL}/start.sh"

    enum class Resultado { SEM_APP, SEM_SCRIPT, SEM_SHELL, INICIADO, ANDROID_ANTIGO }

    /**
     * Só do Android 11 (API 30) em diante: ali a pasta Android/data de um app só é escrita por ele mesmo. No Android 10 um
     * app qualquer com permissão de armazenamento (modo legado) pode trocar o start.sh, e o nosso shell (uid 2000) o
     * executaria. Revisão de segurança 08/12/2026. Pura.
     */
    fun androidSeguro(sdk: Int): Boolean = sdk >= 30

    /** O comando de partida (o mesmo do computador). */
    fun comandoPartida(): String = "sh $SCRIPT"

    /** O comando que diz se o script existe: imprime "sim" só se existir (o shell devolve texto, não código de saída). */
    fun comandoTemScript(): String = "[ -f $SCRIPT ] && echo sim"

    /** Decide o resultado a partir do que o shell respondeu (null = sem shell). Pura, para o teste. */
    fun decidir(instalado: Boolean, existeScript: String?, partida: String?): Resultado = when {
        !instalado -> Resultado.SEM_APP
        existeScript == null -> Resultado.SEM_SHELL
        existeScript.trim() != "sim" -> Resultado.SEM_SCRIPT
        partida == null -> Resultado.SEM_SHELL
        else -> Resultado.INICIADO
    }

    fun instalado(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(RegrasEmprestimo.PACOTE_SHIZUKU_OFICIAL, 0); true
    } catch (_: PackageManager.NameNotFoundException) { false }

    /** Liga o Shizuku oficial. Chamar fora da thread principal (fala com o adb). */
    fun iniciar(ctx: Context, sdk: Int = android.os.Build.VERSION.SDK_INT): Resultado {
        if (!androidSeguro(sdk)) return Resultado.ANDROID_ANTIGO
        val app = ctx.applicationContext
        if (!instalado(app)) return Resultado.SEM_APP
        val tem = TvShell.run(app, comandoTemScript(), 15_000)
        if (tem == null || tem.trim() != "sim") return decidir(true, tem, null)
        return decidir(true, tem, TvShell.run(app, comandoPartida(), 30_000))
    }
}
