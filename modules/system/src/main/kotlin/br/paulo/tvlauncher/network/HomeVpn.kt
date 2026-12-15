package br.paulo.tvlauncher.network

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * VPN da casa (01/12/2026, fase 1 do estudo "Rede do Sofaly", https://claude.ai/artifact/4QsREJJ2gHLNKhJBzTCPMi).
 *
 * Porquê: até aqui o launcher fixava um app de VPN escrito no código (Config.VPN_FIXA, AdGuard VPN em 04/11/2026). Com
 * ele, o 1-Stream parou de baixar a lista de canais e o valor ficou vazio; e a TV só tem UMA vaga de VPN, então um app
 * fixado no código brigaria com a VPN que a família já assina.
 * Para quê: a família escolhe nas Configurações qual app de VPN ela já usa (Rethink, WireGuard, o do provedor) e o
 * Device Owner o mantém sempre ativo, religando no boot (PrivilegioDO.reforcarVpn). Quais apps passam pela VPN é
 * escolha feita dentro do próprio app de VPN (Rethink e WireGuard têm "apps incluídos/excluídos").
 * Como: guarda o pacote escolhido; o PrivilegioDO aplica com setAlwaysOnVpnPackage, SEM lockdown (se a VPN cair, a TV
 * segue com internet). Só desfaz uma VPN que nós mesmos fixamos ([aplicada]): uma "sempre ativa" que a pessoa ligou nas
 * configurações do Android não é tocada.
 *
 * Liga com: Diagnóstico (InternetEmUmaFrase avisa VPN fixada e caída), painel (PainelApps não deixa ocultar o app da VPN),
 * ExtrasDO (trava "parar/limpar" do app da VPN), PlayPolicy.Power.HOME_VPN (não existe na versão da Play).
 */
object HomeVpn {
    private const val PREFS = "home_vpn"
    /** Fora do backup (BackupCompleto.FORA_DE_PROPOSITO): "nós fixamos" só vale no aparelho que fixou. */
    private const val PREFS_LOCAL = "home_vpn_local"
    private const val CHAVE = "pacote"
    private const val CHAVE_APLICADA = "aplicada"
    /** Ação que todo serviço de VPN declara no manifesto (developer.android.com/develop/connectivity/vpn). */
    const val ACAO_VPN = "android.net.VpnService"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun local(ctx: Context) = ctx.getSharedPreferences(PREFS_LOCAL, Context.MODE_PRIVATE)
    /** Meta-data com que um app de VPN diz que não aguenta "sempre ativa" (developer.android.com, VpnService). */
    const val META_SEMPRE_ATIVA = "android.net.VpnService.SUPPORTS_ALWAYS_ON"

    /** Pacote escolhido ("" = nenhum: o launcher não mexe na VPN). */
    fun chosen(ctx: Context): String = prefs(ctx).getString(CHAVE, "") ?: ""

    fun choose(ctx: Context, pacote: String) { prefs(ctx).edit().putString(CHAVE, pacote).apply() }

    /** O pacote que o launcher fixou da última vez ("" = nenhum). Serve para desfazer só o que é nosso. */
    fun aplicada(ctx: Context): String = local(ctx).getString(CHAVE_APLICADA, "") ?: ""

    fun marcarAplicada(ctx: Context, pacote: String) { local(ctx).edit().putString(CHAVE_APLICADA, pacote).apply() }

    /**
     * Apps instalados que têm serviço de VPN e aceitam "sempre ativa", menos o próprio launcher. Precisa da entrada em
     * <queries> do manifesto. Quem declara SUPPORTS_ALWAYS_ON=false fica de fora: o Android recusaria fixá-lo. Quem
     * mira um Android anterior ao 7 (targetSdk < 24) também: o setAlwaysOnVpnPackage recusa, a escolha voltava e o OK
     * caía nele de novo, sem nunca chegar à VPN seguinte da lista (revisão 02/12/2026).
     */
    fun installed(ctx: Context): List<String> = try {
        @Suppress("DEPRECATION")
        val servicos = ctx.packageManager.queryIntentServices(Intent(ACAO_VPN), PackageManager.GET_META_DATA)
        vpnPackages(servicos.filter { aceitaSempreAtiva(it.serviceInfo?.metaData?.getBoolean(META_SEMPRE_ATIVA, true),
                it.serviceInfo?.applicationInfo?.targetSdkVersion ?: 0) }
            .mapNotNull { it.serviceInfo?.packageName }, ctx.packageName)
    } catch (e: Exception) { emptyList() }

    /**
     * Lógica pura (HomeVpnTest). [declarou] = o que o meta-data SUPPORTS_ALWAYS_ON diz (null = o app não declarou nada,
     * e sem declaração vale "aceita"). Só `false` recusa. targetSdk abaixo do Android 7 também recusa: o
     * setAlwaysOnVpnPackage não funciona com ele.
     */
    fun aceitaSempreAtiva(declarou: Boolean?, targetSdk: Int): Boolean =
        declarou != false && targetSdk >= android.os.Build.VERSION_CODES.N

    /** Lógica pura (HomeVpnTest): sem repetidos, sem o próprio launcher, em ordem estável. */
    fun vpnPackages(pacotes: List<String>, nosso: String): List<String> =
        pacotes.filter { it.isNotBlank() && it != nosso }.distinct().sorted()

    /**
     * Próxima opção ao apertar OK na linha: nenhuma → cada VPN instalada → nenhuma.
     * Se a escolhida foi desinstalada (não está na lista), o OK vai para a primeira VPN que existe.
     */
    fun next(atual: String, instaladas: List<String>): String {
        val opcoes = listOf("") + instaladas
        val i = opcoes.indexOf(atual)
        if (i < 0) return instaladas.firstOrNull() ?: ""
        return opcoes[(i + 1) % opcoes.size]
    }

    /**
     * O que aplicar no Device Owner. [atualNoSistema] = getAlwaysOnVpnPackage hoje.
     * Devolve o pacote a fixar, "" para tirar, ou null para não mexer.
     */
    fun plan(escolhida: String, aplicada: String, atualNoSistema: String?): String? = when {
        escolhida.isNotEmpty() -> if (atualNoSistema == escolhida) null else escolhida
        // nada escolhido: só desfaz se a VPN fixada hoje foi posta por nós
        aplicada.isNotEmpty() && atualNoSistema == aplicada -> ""
        else -> null
    }
}
