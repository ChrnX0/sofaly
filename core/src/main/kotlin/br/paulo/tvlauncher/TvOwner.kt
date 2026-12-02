package br.paulo.tvlauncher

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.util.Log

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
        /** Concede uma permissão de execução a [pkg] (setPermissionGrantState). */
        fun grant(ctx: Context, pkg: String, permission: String): Boolean
        /** A política de uma permissão (um dos PERMISSION_GRANT_STATE_*), ou null se não somos donos ou o Android recusou. */
        fun permissionState(ctx: Context, pkg: String, permission: String): Int?
        /** Muda a política de uma permissão (um dos PERMISSION_GRANT_STATE_*). */
        fun setPermission(ctx: Context, pkg: String, permission: String, state: Int): Boolean
        /** O que o dono faz ao nascer e a cada partida: HOME fixa, permissões fixas, travas (PrivilegioDO.aplicar). */
        fun applyPolicies(ctx: Context)
        /** Põe a VPN da casa de pé de novo se ela caiu (PrivilegioDO.reforcarVpn). */
        fun reinforceVpn(ctx: Context)
    }

    @Volatile var owner: Owner? = null

    fun isOwner(ctx: Context): Boolean = owner?.isOwner(ctx) ?: false
    fun pinnedVpn(ctx: Context): String? = owner?.pinnedVpn(ctx)
    fun isHidden(ctx: Context, pkg: String): Boolean = owner?.isHidden(ctx, pkg) ?: false
    fun hide(ctx: Context, pkg: String, hidden: Boolean): Boolean = owner?.hide(ctx, pkg, hidden) ?: false
    /** Concede [permission] a [pkg] como dono (era o PrivilegioDO.conceder; o Bluetooth dos controles de jogo, 01/12/2026). */
    fun grant(ctx: Context, pkg: String, permission: String): Boolean = owner?.grant(ctx, pkg, permission) ?: false
    fun permissionState(ctx: Context, pkg: String, permission: String): Int? = owner?.permissionState(ctx, pkg, permission)
    fun setPermission(ctx: Context, pkg: String, permission: String, state: Int): Boolean =
        owner?.setPermission(ctx, pkg, permission, state) ?: false
    fun applyPolicies(ctx: Context) { owner?.applyPolicies(ctx) }
    fun reinforceVpn(ctx: Context) { owner?.reinforceVpn(ctx) }

    /**
     * Reinicia a TV (API do Device Owner, 01/12/2026: era o PainelControle.reiniciarTv, no :app). null = o Android
     * aceitou; senão o motivo, em português, para o registro de quem pediu (painel, MCP, reparo do Wi-Fi, Sofy).
     * Não passa pelo [owner]: a chamada é do próprio Android, só a pergunta "somos donos?" vem do app.
     */
    fun reboot(ctx: Context): String? {
        if (!isOwner(ctx)) return "o launcher não é mais o dono do aparelho (Device Owner)"
        return try {
            ctx.getSystemService(DevicePolicyManager::class.java).reboot(AppIdentity.admin(ctx)); null
        } catch (e: Exception) { Log.w("TvLauncher.PainelCtl", "reboot: $e"); "o Android recusou: ${e.javaClass.simpleName}" }
    }
}
