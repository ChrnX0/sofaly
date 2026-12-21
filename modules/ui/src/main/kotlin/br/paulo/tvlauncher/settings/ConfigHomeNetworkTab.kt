package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.*
import android.content.Intent
import android.widget.LinearLayout
import br.paulo.tvlauncher.LinhaCfg
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.Dns
import br.paulo.tvlauncher.network.HomeVpn
import br.paulo.tvlauncher.network.Velocidade
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.ExtrasAbas

/** Abas Casa e Rede (movido da ConfigLauncherActivity, Refatoração G, 01/12/2026). */

/** Casa e automações (14/11/2026): automações, a tela Casa e o que se configura pelo celular. */
internal fun ConfigLauncherActivity.abaCasa(c: LinearLayout) {
    // Automações (14/11/2026, ideia 1): o editor único de horários (as antigas Rotinas), botões, eventos e links.
    // 14/12/2026 (Paulo): o celular é só facilitador; a linha abre a tela da TV, o painel faz o mesmo (linhaCelular).
    c.addView(linhaCelular(getString(R.string.aut_titulo), getString(R.string.aut_cfg_det), DestinoPainel.AUTOMACOES) {
        startActivity(Intent(this, AutomacoesActivity::class.java))
    }, lp())
    // Botões do controle (23/11/2026, Paulo não achava: morava só em Extras): toque, segurar, duplo e triplo.
    c.addView(linha(getString(R.string.tec_titulo), getString(R.string.tec_cfg_det), seta = true) {
        startActivity(Intent(this, TeclasActivity::class.java))
    }, lp())
    if (CasaHA.configurado(this)) c.addView(linha(getString(R.string.casa_titulo), getString(R.string.cfg2_casa_det), seta = true) {
        startActivity(Intent(this, CasaActivity::class.java))
    }, lp())
    // Paulo, 14/12/2026: nada do celular pode faltar na TV. Home Assistant e Meu time se ajustam aqui;
    // dentro de cada caixa, "Ajustar no celular" abre o QR da mesma página do painel.
    c.addView(linha(getString(R.string.tvc_casa_titulo), getString(R.string.tvc_casa_det), seta = true) { casaNaTv() }, lp())
    c.addView(linha(getString(R.string.tvc_time_titulo), getString(R.string.qrd_time_det), seta = true) { timeNaTv() }, lp())
    c.addView(linha(getString(R.string.tvp_av_lembrete), "", seta = true) { lembretesDaGradeNaTv() }, lp())
    // Cenas (15/12/2026): criar e apagar agora também na TV; a linha abre a tela, o painel faz o mesmo (linhaCelular).
    c.addView(linhaCelular(getString(R.string.pr_cenas), getString(R.string.tvm_cena_criar_det), DestinoPainel.CENAS) {
        startActivity(Intent(this, CenasActivity::class.java))
    }, lp())
}

// VPN da casa (01/12/2026, HomeVpn): OK passa por "nenhuma" e cada app de VPN instalado (Rethink, WireGuard, o do
// provedor); o escolhido vira "VPN sempre ativa" pelo Device Owner (TvOwner.applyHomeVpn), sem lockdown.
// Antes era o AdGuard VPN fixo no código (Config.VPN_FIXA), retirado. Na versão da Play a linha só mostra o estado.
internal fun ConfigLauncherActivity.vpnAtiva(): Boolean = try {
    val cm = getSystemService(android.net.ConnectivityManager::class.java)
    @Suppress("DEPRECATION")
    cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true }
} catch (e: Exception) { false }

internal fun ConfigLauncherActivity.abaRede(c: LinearLayout) {
    secao(c, getString(R.string.cl_aba_rede))
    // Se o DNS escolhido caiu (Dns.voltarAoAutomaticoSeQuebrado), avisa qual caiu e qual está no lugar até ele voltar.
    val queda = Dns.queda(this)
    // 14/12/2026 (Paulo): o celular é só facilitador; a linha abre a tela da TV, o painel faz o mesmo (linhaCelular).
    c.addView(linhaCelular(getString(R.string.cfg_dns), Dns.rotulo(this) + (if (queda != null) getString(R.string.cfg_dns_reserva, queda.caiu, queda.emUso) else ""), DestinoPainel.DNS) {
        startActivity(Intent(this, DnsActivity::class.java))
    }, lp())
    val podeFixar = br.paulo.tvlauncher.PlayPolicy.allowed(br.paulo.tvlauncher.PlayPolicy.Power.HOME_VPN, br.paulo.tvlauncher.BuildConfig.PLAY)
    // Estado real do sistema (Device Owner), não só a escolha gravada: se a fixação falhou, a linha não mente.
    fun nomeDoApp(p: String) = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() } catch (e: Exception) { p }
    fun vpnDetalhe(): String {
        val p = TvOwner.pinnedVpn(this) ?: ""
        if (p.isEmpty()) return getString(R.string.cl_vpn_nao_fixa)
        return getString(R.string.cl_vpn_sempre_ativa, nomeDoApp(p))
    }
    // A VPN que recusou o "sempre ativa" nesta visita à tela. O próximo OK parte dela, não da escolha gravada: antes,
    // com [A, B, C] e B recusando, a escolha voltava para A e o OK caía em B de novo, sem nunca chegar a C nem a
    // "nenhuma" (caça de 02/12/2026, ângulo primeira instalação).
    var vpnRecusada = ""
    lateinit var linhaVpn: LinhaCfg
    linhaVpn = linha("VPN", vpnDetalhe(), valor = if (vpnAtiva()) getString(R.string.cfg_vpn_conectada) else getString(R.string.cfg_vpn_desconectada)) {
        if (!podeFixar) return@linha
        // Sem Device Owner o Android não deixa fixar VPN: diz isso em vez de o OK não fazer nada (TV recém-instalada).
        if (!TvOwner.isOwner(this)) { linhaVpn.detalhe(getString(R.string.cl_vpn_precisa_dono)); return@linha }
        val instaladas = HomeVpn.installed(this)
        // Dono, mas nenhum app de VPN que aceite "sempre ativa" (HomeVpn.installed já tira quem recusa ou é antigo):
        // diz o que instalar em vez de o OK voltar calado (caça 03/12/2026).
        if (instaladas.isEmpty() && HomeVpn.chosen(this).isEmpty()) { linhaVpn.detalhe(getString(R.string.cl_vpn_nenhuma_instalada)); return@linha }
        val anterior = HomeVpn.chosen(this)
        val proxima = HomeVpn.next(vpnRecusada.ifEmpty { anterior }, instaladas)
        val app = applicationContext
        Fundo.rodar("vpn-casa") {
            HomeVpn.choose(app, proxima)
            // não fixou (sem Device Owner, app recusou): a escolha gravada volta à anterior, e a tela lembra quem recusou
            val fixou = TvOwner.applyHomeVpn(app)
            if (!fixou) HomeVpn.choose(app, anterior)
            runCatching { br.paulo.tvlauncher.observer.SofyLessonsTv.vpnTried(app, proxima, fixou) }   // Sofy, lição do #933
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                vpnRecusada = if (fixou) "" else proxima
                linhaVpn.detalhe(if (!fixou && proxima.isNotEmpty()) getString(R.string.cl_vpn_recusou, nomeDoApp(proxima)) else vpnDetalhe())
            }
        }
    }
    c.addView(linhaVpn, lp())
    lateinit var linhaVelocidade: LinhaCfg
    linhaVelocidade = linha(getString(R.string.cfg_velocidade), getString(R.string.cfg_velocidade_det), seta = true) {
        // Linha própria, fora da fila `trabalho` (auditoria 10/11): na fila única, o PIN esperava o download de 25 MB.
        // Um teste por vez: OK repetido não empilha downloads.
        if (!medindoVelocidade) {
            medindoVelocidade = true
            linhaVelocidade.detalhe(getString(R.string.cfg_testando))
            Fundo.rodar("velocidade") {
                val r = Velocidade.texto(Velocidade.medir())
                medindoVelocidade = false
                ui.post { if (!isDestroyed) linhaVelocidade.detalhe(r) }
            }
        }
    }
    c.addView(linhaVelocidade, lp())
    c.addView(linha(getString(R.string.tvc_roteador_titulo), getString(R.string.tvc_roteador_det), seta = true) { roteadorNaTv() }, lp())
    extrasDaAba(c, ExtrasAbas.Aba.REDE, comSecao = false)
}
