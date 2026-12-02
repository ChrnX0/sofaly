package br.paulo.tvlauncher

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import br.paulo.tvlauncher.panel.PainelFicha

/**
 * O que o launcher sabe de um app instalado, mesmo oculto ou desativado: se é de sistema e o risco de mexer nele
 * (refatoração G, 01/12/2026: eram o PainelApps.infoApp/eSistema/risco, no :app; o PainelApps chama daqui).
 */
object AppFacts {
    @Suppress("DEPRECATION")
    private fun flagsAll(): Int = PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DISABLED_COMPONENTS

    /** As informações do pacote (também oculto ou desativado), ou null se não estiver instalado. */
    fun info(ctx: Context, pkg: String): ApplicationInfo? = try {
        ctx.packageManager.getApplicationInfo(pkg, flagsAll())
    } catch (e: PackageManager.NameNotFoundException) { null }

    fun isSystem(ai: ApplicationInfo): Boolean = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0
    fun isSystem(ctx: Context, pkg: String): Boolean = info(ctx, pkg)?.let { isSystem(it) } ?: false

    /** O risco de ocultar ou desinstalar ([PainelFicha.ESSENCIAL], CUIDADO, SEGURO...), ou null se não instalado. */
    fun risk(ctx: Context, pkg: String): String? = info(ctx, pkg)?.let { PainelFicha.risco(ctx, it, PainelFicha.papeis(ctx)) }
}
