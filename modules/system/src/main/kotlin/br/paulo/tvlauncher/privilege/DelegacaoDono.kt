package br.paulo.tvlauncher.privilege

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import br.paulo.tvlauncher.AppIdentity

/**
 * Delegar escopos do Device Owner a um app que a pessoa escolhe (Play completa, 07/12/2026, riscos-play-completo.md
 * item 10). É o mecanismo OFICIAL do Android (`DevicePolicyManager.setDelegatedScopes`): o dono decide, por app, quais
 * áreas de gestão ele passa; o sistema aplica e o app delegado chama o DevicePolicyManager por conta própria. Substitui,
 * na Play, o servidor Dhizuku embutido (LEND_POWERS, fora da Play), que fazia as chamadas pelo uid do launcher.
 *
 * Só escopos de gestão de apps; ficam de fora certificados, seleção de certificado e os registros de rede e segurança
 * (leem tráfego e atividade da TV). Nunca para o nosso pacote. Revogar = lista vazia. Chamar fora da thread principal
 * não é preciso (são binders rápidos). Não verificado numa TV.
 */
object DelegacaoDono {
    /** O pacote de escopos oferecido: gerir os apps da TV, nada além. */
    val ESCOPOS_OFERECIDOS = listOf(
        "delegation-app-restrictions", "delegation-block-uninstall", "delegation-enable-system-app",
        "delegation-package-access", "delegation-permission-grant", "delegation-install-existing-package",
    )

    /** Escopos que NÃO se oferecem: leem tráfego/atividade da TV ou mexem em certificados. */
    val NUNCA = listOf("delegation-cert-install", "delegation-cert-selection", "delegation-network-logging", "delegation-security-logging")

    enum class Resultado { FEITO, SEM_DONO, NOSSO_PACOTE, FALHOU }

    private fun somosDono(ctx: Context): Boolean = try {
        (ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager).isDeviceOwnerApp(ctx.packageName)
    } catch (_: Exception) { false }

    fun disponivel(ctx: Context): Boolean = Build.VERSION.SDK_INT >= 26 && somosDono(ctx)

    /** O app tem hoje algum dos escopos oferecidos? */
    fun delegado(ctx: Context, pacote: String): Boolean {
        if (!disponivel(ctx)) return false
        val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return try { dpm.getDelegatedScopes(AppIdentity.admin(ctx), pacote).any { it in ESCOPOS_OFERECIDOS } } catch (_: Exception) { false }
    }

    fun delegar(ctx: Context, pacote: String): Resultado = definir(ctx, pacote, ESCOPOS_OFERECIDOS)

    fun revogar(ctx: Context, pacote: String): Resultado = definir(ctx, pacote, emptyList())

    private fun definir(ctx: Context, pacote: String, escopos: List<String>): Resultado {
        if (!disponivel(ctx)) return Resultado.SEM_DONO
        if (pacote == ctx.packageName) return Resultado.NOSSO_PACOTE
        val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return try { dpm.setDelegatedScopes(AppIdentity.admin(ctx), pacote, escopos); Resultado.FEITO } catch (_: Exception) { Resultado.FALHOU }
    }
}
