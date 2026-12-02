package br.paulo.tvlauncher.panel

import android.content.Context
import br.paulo.tvlauncher.privilege.RegrasDono
import br.paulo.tvlauncher.privilege.RegrasEmprestimo
import org.json.JSONArray
import org.json.JSONObject

/**
 * O que o painel web pede ao que mora no :app (refatoração G, fase E, 02/12/2026): os cartões do shell e do Device
 * Owner emprestados (PainelShizuku e PainelDono, presos às bibliotecas do Shizuku e do Dhizuku). Ligado no CoreHooks;
 * sem ligar (testes JVM), os dois aparecem desligados e as mudanças são recusadas.
 */
object PanelHost {
    interface Host {
        fun shellLending(ctx: Context): JSONObject
        fun setShellLending(ctx: Context, pkg: String, allow: Boolean): String?
        fun ownerLending(ctx: Context): JSONObject
        fun setOwnerLending(ctx: Context, pkg: String, action: String): String?
    }

    @Volatile var host: Host? = null

    private const val SEM_APP = "não disponível nesta versão"

    /** O cartão "Shell emprestado": modo, por que está parado, se roda e os apps que pedem (PainelShizuku.estado). */
    fun shellLending(ctx: Context): JSONObject = host?.shellLending(ctx) ?: JSONObject()
        .put("modo", RegrasEmprestimo.Modo.DESLIGADO.name).put("parado", RegrasEmprestimo.Parado.DESLIGADO.name)
        .put("rodando", false).put("apps", JSONArray())

    /** Permite ou revoga o shell de um app (PainelShizuku.mudar). null = feito; senão, o motivo. */
    fun setShellLending(ctx: Context, pkg: String, allow: Boolean): String? {
        val h = host ?: return SEM_APP
        return h.setShellLending(ctx, pkg, allow)
    }

    /** O cartão "Controle de dono emprestado": ligado, por que está parado e os apps autorizados (PainelDono.estado). */
    fun ownerLending(ctx: Context): JSONObject = host?.ownerLending(ctx) ?: JSONObject()
        .put("ligado", false).put("parado", RegrasDono.Parado.DESLIGADO.name).put("apps", JSONArray())

    /** [action]: "revogar", "total" ou "normal" (PainelDono.mudar). null = feito; senão, o motivo. */
    fun setOwnerLending(ctx: Context, pkg: String, action: String): String? {
        val h = host ?: return SEM_APP
        return h.setOwnerLending(ctx, pkg, action)
    }
}
