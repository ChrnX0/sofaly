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
        "delegation-install-existing-package",
    )

    /**
     * Fora do pacote por decisão de segurança (08/12/2026): quem tem `delegation-permission-grant` concede a si mesmo
     * qualquer permissão de execução a qualquer app, o que é poder demais para passar sem aviso. Escopo legado: quem o
     * recebeu na primeira versão perde na varredura ([varrer]).
     */
    const val PERMISSAO = "delegation-permission-grant"

    /**
     * Também fora (08/12/2026, segurança): com `delegation-package-access` o app delegado chama setApplicationHidden e
     * setPackagesSuspended em QUALQUER pacote, inclusive o nosso launcher, e o sistema não deixa o dono impedir (a chamada
     * não passa por nós). Como não há como proteger o Sofaly, o escopo não se oferece. Escopo legado, tirado na varredura.
     */
    const val ACESSO_A_PACOTES = "delegation-package-access"

    /** Escopos que já foram oferecidos e hoje saem na varredura. */
    val LEGADOS = listOf(PERMISSAO, ACESSO_A_PACOTES)

    /** Escopos que NÃO se oferecem: leem tráfego/atividade da TV ou mexem em certificados. */
    val NUNCA = listOf(PERMISSAO, ACESSO_A_PACOTES, "delegation-cert-install", "delegation-cert-selection", "delegation-network-logging", "delegation-security-logging")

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

    /**
     * Quem fica de pé numa varredura: apps delegados que já não estão instalados perdem a delegação; os instalados que
     * ainda têm algum escopo legado ([LEGADOS]) voltam para o pacote atual. Lógica pura (testada).
     */
    fun planoDaVarredura(delegados: Collection<String>, instalado: (String) -> Boolean, comLegado: Collection<String>): Pair<List<String>, List<String>> {
        val (presentes, sumidos) = delegados.distinct().partition(instalado)
        return sumidos to presentes.filter { it in comLegado }
    }

    /** Limpa a delegação de quem foi desinstalado e tira o escopo legado dos que ficaram. Sem dono: não faz nada. */
    fun varrer(ctx: Context) {
        if (!disponivel(ctx)) return
        val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = AppIdentity.admin(ctx)
        try {
            val todos = (ESCOPOS_OFERECIDOS + LEGADOS).flatMap { dpm.getDelegatePackages(admin, it).orEmpty() }.filter { it != ctx.packageName }
            val legado = LEGADOS.flatMap { dpm.getDelegatePackages(admin, it).orEmpty() }
            val (sumidos, trocar) = planoDaVarredura(todos, { instalado(ctx, it) }, legado)
            sumidos.forEach { revogar(ctx, it) }
            trocar.forEach { definir(ctx, it, ESCOPOS_OFERECIDOS) }
        } catch (_: Exception) { } // limpeza do aviso de delegação; já estando solto, não muda nada
    }

    private fun instalado(ctx: Context, pacote: String): Boolean = try { ctx.packageManager.getPackageInfo(pacote, 0); true } catch (_: Exception) { false }

    /**
     * Fica de olho em PACKAGE_FULLY_REMOVED enquanto o launcher vive: desinstalou o app delegado, a delegação sai junto
     * (não sobra escopo para um app de mesmo nome que a pessoa instale depois). Ligado uma vez, em LauncherApp.onCreate.
     */
    fun vigiarRemocoes(ctx: Context) {
        val app = ctx.applicationContext
        val aviso = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: android.content.Intent) {
                val pacote = i.data?.schemeSpecificPart ?: return
                if (i.getBooleanExtra(android.content.Intent.EXTRA_REPLACING, false)) return
                if (pacote != app.packageName) revogar(app, pacote)
            }
        }
        val f = android.content.IntentFilter(android.content.Intent.ACTION_PACKAGE_FULLY_REMOVED).apply { addDataScheme("package") }
        try { if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(aviso, f, Context.RECEIVER_NOT_EXPORTED) else app.registerReceiver(aviso, f) } catch (_: Exception) { } // receptor do aviso é opcional; a delegação funciona sem ele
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
