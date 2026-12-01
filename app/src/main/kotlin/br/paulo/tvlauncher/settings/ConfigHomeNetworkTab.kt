package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.*
import br.paulo.tvlauncher.ConfigLauncherActivity.LinhaCfg
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Planos
import br.paulo.tvlauncher.settings.PlanosTv
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.PinNaTela
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.family.UsoLocal
import br.paulo.tvlauncher.family.UsoTv
import br.paulo.tvlauncher.home.SofalyWordmark
import br.paulo.tvlauncher.home.WrapRow
import br.paulo.tvlauncher.settings.linhasAoLigar
import br.paulo.tvlauncher.mcp.McpServidor
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.Dns
import br.paulo.tvlauncher.network.HomeVpn
import br.paulo.tvlauncher.network.Velocidade
import br.paulo.tvlauncher.network.WifiVisita
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.panel.MtpNaRede
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.panel.PinSeguro
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.player.ContaIptv
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.privilege.Debloat
import br.paulo.tvlauncher.privilege.PrivilegioDO
import br.paulo.tvlauncher.screensaver.SleepingHome
import br.paulo.tvlauncher.screensaver.SleepingLook
import br.paulo.tvlauncher.screensaver.SleepingLookNomes
import br.paulo.tvlauncher.settings.AjudaQr
import br.paulo.tvlauncher.settings.BuscaAjustes
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.home.IconeCruz
import br.paulo.tvlauncher.settings.ExtrasAbas
import br.paulo.tvlauncher.settings.ExtrasTv
import br.paulo.tvlauncher.settings.Fontes
import br.paulo.tvlauncher.settings.Manual
import br.paulo.tvlauncher.settings.VisualCodigoTv
import br.paulo.tvlauncher.settings.abaAjuda
import br.paulo.tvlauncher.settings.abaAparencia
import br.paulo.tvlauncher.settings.abaAvancado
import br.paulo.tvlauncher.settings.abaConta
import br.paulo.tvlauncher.settings.abaParental
import br.paulo.tvlauncher.settings.abaSistema
import br.paulo.tvlauncher.settings.itemDaBusca
import br.paulo.tvlauncher.settings.lembrarRecente
import br.paulo.tvlauncher.settings.mostrarBusca
import br.paulo.tvlauncher.settings.pedirPinParental
import br.paulo.tvlauncher.settings.voltarAoMenu
import br.paulo.tvlauncher.settings.SidePanel
import br.paulo.tvlauncher.settings.PortasConfig
import br.paulo.tvlauncher.settings.menuDaPorta
import br.paulo.tvlauncher.settings.mostrarPortas
import br.paulo.tvlauncher.settings.guiaDaAba
import br.paulo.tvlauncher.settings.naGrade
import br.paulo.tvlauncher.settings.recolherNoSimples
import br.paulo.tvlauncher.weather.LocalClima
import java.util.concurrent.Executors

/** Abas Casa e Rede (movido da ConfigLauncherActivity, Refatoração G, 01/12/2026). */

/** Casa e automações (14/11/2026): automações, a tela Casa e o que se configura pelo celular. */
internal fun ConfigLauncherActivity.abaCasa(c: LinearLayout) {
    // Automações (14/11/2026, ideia 1): o editor único de horários (as antigas Rotinas), botões, eventos e links.
    c.addView(linha(getString(R.string.aut_titulo), getString(R.string.aut_cfg_det), seta = true) {
        startActivity(Intent(this, AutomacoesActivity::class.java))
    }, lp())
    // Botões do controle (23/11/2026, Paulo não achava: morava só em Extras): toque, segurar, duplo e triplo.
    c.addView(linha(getString(R.string.tec_titulo), getString(R.string.tec_cfg_det), seta = true) {
        startActivity(Intent(this, TeclasActivity::class.java))
    }, lp())
    if (CasaHA.configurado(this)) c.addView(linha(getString(R.string.casa_titulo), getString(R.string.cfg2_casa_det), seta = true) {
        startActivity(Intent(this, CasaActivity::class.java))
    }, lp())
    // Ideia 43: o que só se configura pelo painel web, com o QR que abre a página certa no celular.
    secao(c, getString(R.string.cfg2_sec_celular))
    linhaQr(c, DestinoPainel.CENAS, R.string.qrd_cenas, R.string.qrd_cenas_det)
    linhaQr(c, DestinoPainel.CASA, R.string.qrd_casa, R.string.qrd_casa_det)
    linhaQr(c, DestinoPainel.TIME, R.string.qrd_time, R.string.qrd_time_det)
}

// VPN da casa (01/12/2026, HomeVpn): OK passa por "nenhuma" e cada app de VPN instalado (Rethink, WireGuard, o do
// provedor); o escolhido vira "VPN sempre ativa" pelo Device Owner (PrivilegioDO.aplicarVpnDaCasa), sem lockdown.
// Antes era o AdGuard VPN fixo no código (Config.VPN_FIXA), retirado. Na versão da Play a linha só mostra o estado.
internal fun ConfigLauncherActivity.vpnAtiva(): Boolean = try {
    val cm = getSystemService(android.net.ConnectivityManager::class.java)
    @Suppress("DEPRECATION")
    cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true }
} catch (e: Exception) { false }

internal fun ConfigLauncherActivity.abaRede(c: LinearLayout) {
    secao(c, getString(R.string.cl_aba_rede))
    // Se o DNS fixo caiu e o launcher voltou para o automático (Dns.voltarAoAutomaticoSeQuebrado), avisa aqui.
    val caiu = Dns.servidorQueCaiu(this)
    c.addView(linha(getString(R.string.cfg_dns), Dns.rotulo(this) + (if (caiu != null) getString(R.string.cfg_dns_caiu, caiu) else ""), seta = true) {
        startActivity(Intent(this, DnsActivity::class.java))
    }, lp())
    val podeFixar = br.paulo.tvlauncher.PlayPolicy.allowed(br.paulo.tvlauncher.PlayPolicy.Power.HOME_VPN, br.paulo.tvlauncher.BuildConfig.PLAY)
    // Estado real do sistema (Device Owner), não só a escolha gravada: se a fixação falhou, a linha não mente.
    fun vpnDetalhe(): String {
        val p = PrivilegioDO.vpnFixada(this) ?: ""
        if (p.isEmpty()) return getString(R.string.cl_vpn_nao_fixa)
        val nome = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() } catch (e: Exception) { p }
        return getString(R.string.cl_vpn_sempre_ativa, nome)
    }
    lateinit var linhaVpn: LinhaCfg
    linhaVpn = linha("VPN", vpnDetalhe(), valor = if (vpnAtiva()) getString(R.string.cfg_vpn_conectada) else getString(R.string.cfg_vpn_desconectada)) {
        if (!podeFixar) return@linha
        val instaladas = HomeVpn.installed(this)
        if (instaladas.isEmpty() && HomeVpn.chosen(this).isEmpty()) return@linha
        val anterior = HomeVpn.chosen(this)
        val app = applicationContext
        Fundo.rodar("vpn-casa") {
            HomeVpn.choose(app, HomeVpn.next(anterior, instaladas))
            // não fixou (sem Device Owner, app recusou): a escolha volta, para a próxima ida não pular ninguém
            if (!PrivilegioDO.aplicarVpnDaCasa(app)) HomeVpn.choose(app, anterior)
            runOnUiThread { if (!isDestroyed) linhaVpn.detalhe(vpnDetalhe()) }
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
    linhaQr(c, DestinoPainel.ROTEADOR, R.string.qrd_roteador, R.string.qrd_roteador_det)
    extrasDaAba(c, ExtrasAbas.Aba.REDE, comSecao = false)
}
