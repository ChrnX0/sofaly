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

/** Aba Acesso remoto e os QRs do painel (movido da ConfigLauncherActivity, Refatoração G, 01/12/2026). */

internal fun ConfigLauncherActivity.abaRemoto(c: LinearLayout) {
    // Painel no navegador (PainelWeb.kt): administrar a TV pelo celular/computador da casa, com PIN.
    secao(c, getString(R.string.cl_painel_navegador))
    lateinit var linhaPainel: LinhaCfg
    lateinit var linhaPin: LinhaCfg
    fun detalhePainel(): String = when {
        !PainelArmazem.temPin(this) -> getString(R.string.cl_painel_defina)
        PainelArmazem.desligadoPorErros(this) -> getString(R.string.cl_painel_desligou)
        PainelArmazem.ligado(this) && PainelWeb.ligado() -> getString(R.string.cl_painel_abra, PainelWeb.endereco() ?: getString(R.string.cl_sem_rede))
        PainelArmazem.ligado(this) -> getString(R.string.cl_painel_porta, Config.PAINEL_PORTA)
        else -> getString(R.string.cl_painel_det)
    }
    fun ligadoPainel() = PainelArmazem.ligado(this) && PainelArmazem.temPin(this) && !PainelArmazem.desligadoPorErros(this)
    linhaPainel = linha(getString(R.string.cl_painel), detalhePainel(), chave = ligadoPainel()) {
        when {
            !PainelArmazem.temPin(this) -> linhaPainel.detalhe(getString(R.string.cl_painel_pin_primeiro))
            PainelArmazem.desligadoPorErros(this) -> {
                PainelArmazem.definirDesligadoPorErros(this, false)
                PainelArmazem.definirLigado(this, true)
                PainelWeb.recomecar(this)
            }
            else -> {
                PainelArmazem.definirLigado(this, !PainelArmazem.ligado(this))
                PainelWeb.ajustar(this)
            }
        }
        if (PainelArmazem.temPin(this)) {
            linhaPainel.ligado(ligadoPainel()); linhaPainel.detalhe(detalhePainel())
            // A porta abre numa thread à parte: confere de novo daqui a pouco.
            ui.postDelayed({ if (!isDestroyed) linhaPainel.detalhe(detalhePainel()) }, 800)
        }
    }
    c.addView(linhaPainel, lp())
    linhaPin = linha(getString(R.string.cl_cf_pin), getString(R.string.cl_pin_det),
        valor = if (PainelArmazem.temPin(this)) getString(R.string.cl_definido) else getString(R.string.cl_nao_definido)) {
        // Trocar um PIN que já existe pede o PIN atual: senão qualquer um no controle trocava e desligava o parental.
        val trocar = { definirNovoPin(linhaPin) {
            linhaPin.valor(getString(R.string.cl_definido))
            linhaPainel.ligado(ligadoPainel()); linhaPainel.detalhe(detalhePainel())
            ui.postDelayed({ if (!isDestroyed) linhaPainel.detalhe(detalhePainel()) }, 800)
        } }
        if (PainelArmazem.temPin(this)) pedirPinParental(getString(R.string.cl_pin_atual), trocar) else trocar()
    }
    c.addView(linhaPin, lp())
    // Entrar pelo celular sem digitar o PIN (EntrarPeloQrActivity). Com alguma trava para criança ligada (controle
    // parental, hora de dormir, PIN para mexer na HOME), quem está na TV pode ser uma criança: pede o PIN antes.
    c.addView(linha(getString(R.string.cl_entrar_celular), getString(R.string.cl_entrar_celular_det), seta = true) {
        abrirQrPainel(null, null)
    }, lp())
    val acessos = PainelArmazem.resumoRegistro(this, 3)
    c.addView(info(getString(R.string.cl_ultimos), if (acessos.isEmpty()) getString(R.string.cl_nenhum_ainda) else acessos.joinToString("\n"), maxLinhas = 4), lp())

    // A TV como unidade de rede (PainelDav, 14/11/2026): WebDAV na porta https do painel, senha = PIN. Desligada
    // por padrão; a mesma chave existe na aba Configurações do painel (PainelConfig "unidadeRede").
    secao(c, getString(R.string.ur_secao))
    lateinit var linhaUnidade: LinhaCfg
    fun detalheUnidade(): String = when {
        !PainelArmazem.unidadeRede(this) -> getString(R.string.ur_det)
        !PainelArmazem.podeLigar(this) -> getString(R.string.ur_painel)
        else -> PainelWeb.enderecoUnidade(this)?.let { getString(R.string.ur_abra, it) } ?: getString(R.string.ur_https)
    }
    linhaUnidade = linha(getString(R.string.ur_titulo), detalheUnidade(), chave = PainelArmazem.unidadeRede(this)) {
        PainelArmazem.definirUnidadeRede(this, !PainelArmazem.unidadeRede(this))
        PainelWeb.unidadeRedeMudou(this)
        linhaUnidade.ligado(PainelArmazem.unidadeRede(this)); linhaUnidade.detalhe(detalheUnidade())
    }
    c.addView(linhaUnidade, lp())
    // Quem já foi aceito na TV para o MTP pela rede (MtpNaRede). OK esquece todos: cada computador pergunta de novo.
    lateinit var linhaPcs: LinhaCfg
    fun detalhePcs(): String = MtpNaRede.permitidos(this).let {
        if (it.isEmpty()) getString(R.string.mtp_pcs_nenhum) else getString(R.string.mtp_pcs_lista, it.joinToString(", "))
    }
    linhaPcs = linha(getString(R.string.mtp_pcs), detalhePcs()) {
        if (MtpNaRede.permitidos(this).isNotEmpty()) {
            MtpNaRede.esquecerTodos(this)
            android.widget.Toast.makeText(this, R.string.mtp_pcs_esquecidos, android.widget.Toast.LENGTH_SHORT).show()
            linhaPcs.detalhe(detalhePcs())
        }
    }
    c.addView(linhaPcs, lp())

    // Claude pela internet (McpServidor + TunelTailscale, 05/11/2026). A chave do Tailscale se cola no painel (PIN).
    secao(c, getString(R.string.cl_claude_internet))
    lateinit var linhaMcp: LinhaCfg
    fun detalheMcp(): String {
        val nome = TunelTailscale.nome(this)
        return when {
            !PainelArmazem.temPin(this) -> getString(R.string.cl_mcp_pin)
            !McpServidor.ligado(this) -> getString(R.string.cl_mcp_off)
            TunelTailscale.urlLogin != null || TunelTailscale.urlAtivar != null -> getString(R.string.cl_mcp_tailscale)
            TunelTailscale.rodando() && nome != null -> "https://$nome/mcp"
            else -> getString(R.string.cl_mcp_subindo, TunelTailscale.ultimoErro(this)?.let { getString(R.string.cl_ultimo_erro, it) } ?: "")
        }
    }
    linhaMcp = linha(getString(R.string.cl_acesso_claude), detalheMcp(), chave = McpServidor.ligado(this)) {
        if (!PainelArmazem.temPin(this)) { linhaMcp.detalhe(detalheMcp()); return@linha }
        McpServidor.definirLigado(this, !McpServidor.ligado(this))
        linhaMcp.ligado(McpServidor.ligado(this)); linhaMcp.detalhe(detalheMcp())
        ui.postDelayed({ if (!isDestroyed) linhaMcp.detalhe(detalheMcp()) }, 3000)
    }
    c.addView(linhaMcp, lp())
    c.addView(linha(getString(R.string.cl_conectar_qr), getString(R.string.cl_conectar_qr_det), seta = true) {
        startActivity(Intent(this, ConectarClaudeActivity::class.java))
    }, lp())
    lateinit var linhaRede: LinhaCfg
    linhaRede = linha(getString(R.string.cl_rede_tailscale), getString(R.string.cl_rede_tailscale_det),
        chave = TunelTailscale.redeLigada(this)) {
        TunelTailscale.definirRede(this, !TunelTailscale.redeLigada(this)); linhaRede.ligado(TunelTailscale.redeLigada(this))
    }
    c.addView(linhaRede, lp())
    lateinit var linhaShell: LinhaCfg
    linhaShell = linha(getString(R.string.cl_shell_claude), getString(R.string.cl_shell_claude_det),
        chave = McpServidor.shellLigado(this)) {
        McpServidor.definirShell(this, !McpServidor.shellLigado(this)); linhaShell.ligado(McpServidor.shellLigado(this))
    }
    c.addView(linhaShell, lp())
    lateinit var linhaLogins: LinhaCfg
    linhaLogins = linha(getString(R.string.cl_logins), "", valor = getString(R.string.cl_ativos, McpServidor.logins(this))) {
        McpServidor.revogar(this)
        linhaLogins.valor(getString(R.string.cl_ativos, McpServidor.logins(this))); linhaLogins.detalhe(getString(R.string.cl_revogados))
    }
    c.addView(linhaLogins, lp())
    extrasDaAba(c, ExtrasAbas.Aba.REMOTO)
}

/**
 * Abre o QR de entrada no painel ([EntrarPeloQrActivity]); com [destino], o celular entra já naquela página.
 * Com alguma trava para criança ligada (controle parental, hora de dormir, PIN para mexer na HOME), quem está na
 * TV pode ser uma criança: pede o PIN antes.
 */
internal fun ConfigLauncherActivity.abrirQrPainel(destino: DestinoPainel?, titulo: String?) {
    val abrir = {
        startActivity(Intent(this, EntrarPeloQrActivity::class.java)
            .putExtra(EntrarPeloQrActivity.EXTRA_DESTINO, destino?.name).putExtra(EntrarPeloQrActivity.EXTRA_TITULO, titulo))
    }
    when {
        !PainelArmazem.podeLigar(this) || !PainelWeb.ligado() -> aviso(getString(R.string.cl_ligue_painel))
        PlayerArmazem.parental(this).ligado || Extras.ligado(this, Extras.Chave.HORA_DORMIR) ||
            Extras.ligado(this, Extras.Chave.PIN_HOME) -> pedirPinParental(getString(R.string.cl_pin_painel), abrir)
        else -> abrir()
    }
}

/** Linha "<algo> pelo celular": mostra o QR que entra no painel já em [destino]. */
internal fun ConfigLauncherActivity.linhaQr(c: LinearLayout, destino: DestinoPainel, titulo: Int, detalhe: Int) {
    val t = getString(titulo)
    c.addView(linha(t, getString(detalhe), seta = true) { abrirQrPainel(destino, t) }, lp())
}
