package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.*
import android.content.Intent
import android.widget.LinearLayout
import br.paulo.tvlauncher.LinhaCfg
import br.paulo.tvlauncher.mcp.McpServidor
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.HomeLan
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.panel.MtpNaRede
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.ExtrasAbas
import br.paulo.tvlauncher.settings.pedirPinParental
import br.paulo.tvlauncher.panel.enderecoUnidade
import br.paulo.tvlauncher.panel.unidadeRedeMudou

/** Aba Acesso remoto e os QRs do painel (movido da ConfigLauncherActivity, Refatoração G, 01/12/2026). */

internal fun ConfigLauncherActivity.abaRemoto(c: LinearLayout) {
    // Painel no navegador (PainelWeb.kt): administrar a TV pelo celular/computador da casa, com PIN.
    secao(c, getString(R.string.cl_painel_navegador))
    lateinit var linhaPainel: LinhaCfg
    lateinit var linhaPin: LinhaCfg
    fun detalhePainel(): String = when {
        !PainelArmazem.temPin(this) -> getString(R.string.cl_painel_defina)
        PainelArmazem.desligadoPorErros(this) -> getString(R.string.cl_painel_desligou)
        PainelArmazem.ligado(this) && PainelWeb.ligado() -> getString(R.string.cl_painel_abra, HomeLan.panelUrl() ?: getString(R.string.cl_sem_rede))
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
    // Celulares com acesso e convites (21/12/2026): revogar e convidar sem outro celular. Pede o PIN, como no painel.
    c.addView(linha(getString(R.string.tvf_acessos), getString(R.string.tvf_acessos_det), seta = true) { pedirPinParental { acessosNaTv() } }, lp())
    c.addView(linha(getString(R.string.tvp_digital), "", seta = true) { pedirPinParental { digitaisNaTv() } }, lp())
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
        startActivity(TvScreens.intent(this, TvScreens.CONNECT_CLAUDE))
    }, lp())
    lateinit var linhaRede: LinhaCfg
    linhaRede = linha(getString(R.string.cl_rede_tailscale), getString(R.string.cl_rede_tailscale_det),
        chave = TunelTailscale.redeLigada(this)) {
        TunelTailscale.definirRede(this, !TunelTailscale.redeLigada(this)); linhaRede.ligado(TunelTailscale.redeLigada(this))
    }
    c.addView(linhaRede, lp())
    // Na Play a ferramenta executar_shell não existe (PlayPolicy.PLAY_REMOVED_MCP_TOOLS): a chave não ligaria nada.
    if (PlayPolicy.mcpToolAllowed("executar_shell", BuildConfig.PLAY)) {
        lateinit var linhaShell: LinhaCfg
        linhaShell = linha(getString(R.string.cl_shell_claude), getString(R.string.cl_shell_claude_det),
            chave = McpServidor.shellLigado(this)) {
            McpServidor.definirShell(this, !McpServidor.shellLigado(this)); linhaShell.ligado(McpServidor.shellLigado(this))
        }
        c.addView(linhaShell, lp())
    }
    lateinit var linhaLogins: LinhaCfg
    linhaLogins = linha(getString(R.string.cl_logins), "", valor = getString(R.string.cl_ativos, McpServidor.logins(this))) {
        McpServidor.revogar(this)
        linhaLogins.valor(getString(R.string.cl_ativos, McpServidor.logins(this))); linhaLogins.detalhe(getString(R.string.cl_revogados))
    }
    c.addView(linhaLogins, lp())
    // Chave do Tailscale, login Google, domínios de IA e o link do recado (RemoteAccessOnTv.kt, 21/12/2026): antes só no
    // painel. Cada um abre um caminho para dentro da casa, então todos pedem o PIN.
    c.addView(linha(getString(R.string.tvp_ts_chave), "", seta = true) { pedirPinParental { tailscaleNaTv() } }, lp())
    c.addView(linha(getString(R.string.tvp_google), "", seta = true) { pedirPinParental { loginGoogleNaTv { recarregarAba() } } }, lp())
    c.addView(linha(getString(R.string.tvp_ia_apps), "", seta = true) { pedirPinParental { appsDeIaNaTv() } }, lp())
    c.addView(linha(getString(R.string.tvp_recado), getString(R.string.extras_RECADO_LINK), seta = true) { pedirPinParental { linkDoRecadoNaTv() } }, lp())
    extrasDaAba(c, ExtrasAbas.Aba.REMOTO)
}

/**
 * Abre o QR de entrada no painel ([EntrarPeloQrActivity]); com [destino], o celular entra já naquela página.
 * Com alguma trava para criança ligada (controle parental, hora de dormir, PIN para mexer na HOME), quem está na
 * TV pode ser uma criança: pede o PIN antes.
 */
internal fun ConfigLauncherActivity.abrirQrPainel(destino: DestinoPainel?, titulo: String?) {
    val abrir = {
        startActivity(TvScreens.intent(this, TvScreens.PANEL_QR)
            .putExtra(TvScreens.PANEL_QR_EXTRA_TARGET, destino?.name).putExtra(TvScreens.PANEL_QR_EXTRA_TITLE, titulo))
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

/**
 * Linha de uma tela que também se ajusta pelo painel no celular. Regra do Paulo (14/12/2026): o celular é só um
 * facilitador, nada que se faz nele pode faltar na TV. Por isso o OK abre sempre a tela da TV ([naTv]); [destino] é o
 * cartão do painel equivalente, para o atalho "Fazer no celular" de dentro da tela.
 */
internal fun ConfigLauncherActivity.linhaCelular(titulo: String, detalhe: String, @Suppress("UNUSED_PARAMETER") destino: DestinoPainel, naTv: () -> Unit): LinhaCfg =
    linha(titulo, detalhe, seta = true) { naTv() }

/** O painel pode abrir agora: só então o QR leva a algum lugar. */
internal fun ConfigLauncherActivity.painelNoCelular(): Boolean = PainelArmazem.podeLigar(this) && PainelWeb.ligado()
