package br.paulo.tvlauncher

import android.content.Context

/**
 * O Device Owner (PrivilegioDO, no :app) visto de fora do app (refatoração G, 30/11/2026). Só as perguntas e ações que
 * as regras de área usam. O LauncherApp liga o [owner] na partida (CoreHooks). Sem ele: não somos donos, nada está
 * oculto e [hide] não faz nada (false).
 */
object TvOwner {
    interface Owner {
        fun isOwner(ctx: Context): Boolean
        fun pinnedVpn(ctx: Context): String?
        fun isHidden(ctx: Context, pkg: String): Boolean
        fun hide(ctx: Context, pkg: String, hidden: Boolean): Boolean
    }

    @Volatile var owner: Owner? = null

    fun isOwner(ctx: Context): Boolean = owner?.isOwner(ctx) ?: false
    fun pinnedVpn(ctx: Context): String? = owner?.pinnedVpn(ctx)
    fun isHidden(ctx: Context, pkg: String): Boolean = owner?.isHidden(ctx, pkg) ?: false
    fun hide(ctx: Context, pkg: String, hidden: Boolean): Boolean = owner?.hide(ctx, pkg, hidden) ?: false
}
