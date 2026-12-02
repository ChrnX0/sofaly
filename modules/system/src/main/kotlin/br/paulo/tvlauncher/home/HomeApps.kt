package br.paulo.tvlauncher.home

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import br.paulo.tvlauncher.Config

/**
 * A regra única de "quais apps a HOME mostra" (refatoração G, 02/12/2026). Antes ela estava copiada em três lugares
 * (HomeAppLoader, PedidoIa.appsDaHome e AppsEscolhaActivity) e cada cópia podia andar sozinha: um app que a HOME
 * mostra e a IA não deixa abrir, ou o contrário. Agora as três perguntam aqui.
 */
object HomeApps {
    /** As activities de TV instaladas (categoria LEANBACK_LAUNCHER): o que aparece no menu de uma TV. */
    fun launcherActivities(ctx: Context): List<ResolveInfo> =
        ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0)

    /** Nós mesmos e o app de Configurações da TV nunca entram na lista de apps. */
    fun isOurs(ctx: Context, pacote: String): Boolean = pacote == ctx.packageName || pacote == Config.PACOTE_CONFIG

    /** Instalado por você (FLAG_SYSTEM == 0). */
    fun installedByUser(ri: ResolveInfo): Boolean = (ri.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) == 0

    /** A regra da HOME: instalado por você, ou de sistema que a HOME sempre mostra ([Config.SEMPRE_MOSTRAR]). */
    fun shows(ri: ResolveInfo): Boolean = installedByUser(ri) || ri.activityInfo.packageName in Config.SEMPRE_MOSTRAR
}
