package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.*
import android.content.Intent
import android.widget.FrameLayout
import android.widget.LinearLayout
import br.paulo.tvlauncher.LinhaCfg
import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.network.WifiVisita
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Planos
import br.paulo.tvlauncher.settings.PlanosTv
import br.paulo.tvlauncher.settings.abaParental
import br.paulo.tvlauncher.settings.pedirPinParental
import br.paulo.tvlauncher.family.AgendaPerfisTv
import br.paulo.tvlauncher.family.CuidarDeLongeTv
import br.paulo.tvlauncher.family.FamiliaConectada
import br.paulo.tvlauncher.family.ModoHospede

/** Aba Família e o modo hóspede (movido da ConfigLauncherActivity, Refatoração G, 01/12/2026). */

/** Família (14/11/2026): o controle parental e, embaixo, as visitas (modo visita e os apps que ele esconde). */
internal fun ConfigLauncherActivity.abaFamilia(c: LinearLayout) {
    abaParental(c)
    // Agenda da família (degrau 2, AgendaPerfisTv): o perfil troca sozinho no horário. Atrás do PIN dos pais.
    // 14/12/2026: o painel faz a função inteira (cartaoAgendaFamilia: lista, apagar, perfil + dias + hora, PIN ao salvar);
    // com o painel ligado a linha leva ao celular (QR) e a tela da TV fica em Extras › Direto na TV.
    val agfTitulo = getString(R.string.agf_titulo)
    c.addView(linha(agfTitulo, getString(R.string.agf_cfg_det, AgendaPerfisTv.lista(this).size),
        valor = if (painelNoCelular()) getString(R.string.cfg_no_celular) else null, seta = true) {
        if (painelNoCelular()) { abrirQrPainel(DestinoPainel.AGENDA_FAMILIA, agfTitulo); return@linha }
        pedirPinParental(getString(R.string.cl_pin_painel)) {
            reconstruirAoVoltar = true
            startActivity(Intent(this, AgendaFamiliaActivity::class.java))
        }
    }, lp())
    // Família conectada (degrau 3, FamiliaConectada.kt): filhos e netos mandam foto e recado por um link. Atrás do PIN
    // dos pais (o link abre a TV para quem o tiver). Abrir a tela liga o link; "Desligar" lá dentro desliga.
    // 14/12/2026 (Paulo): o painel faz a função inteira (cartaoFamiliaConectada, PanelConnectedFamily); com o painel
    // ligado a linha leva ao celular (QR no cartão) e a tela da TV fica em Extras › Direto na TV.
    val famcTitulo = getString(R.string.famc_titulo)
    c.addView(linha(famcTitulo, getString(if (FamiliaConectada.ligado(this)) R.string.famc_ligado else R.string.famc_det),
        valor = if (painelNoCelular()) getString(R.string.cfg_no_celular) else null, seta = true) {
        // Plano (17/11/2026): o link de fora de casa é Pro; quem já ligou antes ainda entra para DESLIGAR.
        if (!FamiliaConectada.ligado(this) && !PlanosTv.pedir(this, Planos.Recurso.FAMILIA_LINK)) return@linha
        if (painelNoCelular()) { abrirQrPainel(DestinoPainel.FAMILIA_CONECTADA, famcTitulo); return@linha }
        pedirPinParental(getString(R.string.cl_pin_painel)) {
            reconstruirAoVoltar = true
            startActivity(TvScreens.intent(this, TvScreens.CONNECTED_FAMILY))
        }
    }, lp())
    // Outras casas (26/11/2026, CasasActivity): ligar a TV de um parente por código de 8 letras para Assistir junto, sem
    // Tailscale. Atrás do PIN dos pais (uma casa ligada pode mandar convites para esta TV).
    // 14/12/2026: o painel faz a função inteira (cartaoCasas: mostrar e digitar código, conferir os 4 números, lista e
    // remover com PIN); com o painel ligado a linha leva ao celular (QR) e a tela da TV fica em Extras › Direto na TV.
    val casasTitulo = getString(R.string.casas_menu)
    c.addView(linha(casasTitulo, getString(R.string.casas_menu_det),
        valor = if (painelNoCelular()) getString(R.string.cfg_no_celular) else null, seta = true) {
        if (painelNoCelular()) { abrirQrPainel(DestinoPainel.CASAS, casasTitulo); return@linha }
        pedirPinParental(getString(R.string.cl_pin_painel)) {
            reconstruirAoVoltar = true
            startActivity(Intent(this, CasasActivity::class.java))
        }
    }, lp())
    // Cuidar de longe (ideias 77-79, 15/11/2026): pedido de ajuda, lembrete com aviso, TV que não ligou. Desligado de fábrica.
    secao(c, getString(R.string.cuidar_titulo))
    // Vieses fase 2 (11/12/2026): lembretes e contatos se ajustam no celular; o "sim" de quem mora segue na TV (painel: "Perguntar na TV").
    c.addView(linhaCelular(getString(R.string.cuidar_titulo), getString(
        if (CuidarDeLonge.consentido(CuidarDeLongeTv.config(this))) R.string.cuidar_cfg_ligado else R.string.cuidar_cfg_det), DestinoPainel.CUIDAR) {
        reconstruirAoVoltar = true
        startActivity(TvScreens.intent(this, TvScreens.CARE_FROM_AFAR))
    }, lp())
    secao(c, getString(R.string.cfg2_sec_visitas))
    // Modo visita (ModoVisita.kt): esconde perfil, agenda e os apps marcados, até desligar. Na HOME, com o modo
    // ligado, o OK na bolinha do perfil oferece "Sair" (o popup não abre).
    lateinit var linhaVisita: LinhaCfg
    linhaVisita = linha(getString(R.string.cfg_visita), getString(R.string.cl_visita_det),
        chave = ModoVisita.ativo(this)) {
        ModoVisita.definir(this, !ModoVisita.ativo(this))
        linhaVisita.ligado(ModoVisita.ativo(this))
    }
    c.addView(linhaVisita, lp())
    // Wi-Fi das visitas em QR (ideia 54): OK configura; com a rede gravada, uma 2ª linha mostra o QR.
    c.addView(linha(getString(R.string.l51_wifi_titulo),
        WifiVisita.rede(this).ifEmpty { getString(R.string.l51_wifi_nao) }, seta = true) {
        WifiVisita.pedir(this) { if (it) recarregarAba() }
    }, lp())
    if (WifiVisita.configurado(this)) c.addView(linha(getString(R.string.l51_wifi_qr_titulo), "", seta = true) {
        WifiVisita.mostrarQr(this)
    }, lp())
    // A lista de apps do modo visita era longa e ficava aberta aqui; agora é uma tela própria (AppsEscolhaActivity).
    // 14/12/2026: com o painel ligado, vai ao cartão de listas de apps no celular (chip "visita"); a tela da TV fica em Extras.
    c.addView(linhaCelular(getString(R.string.cl_apps_visita), getString(R.string.cfg2_apps_visita_det), DestinoPainel.APPS_ESCOLHA) {
        startActivity(Intent(this, AppsEscolhaActivity::class.java).putExtra(AppsEscolhaActivity.EXTRA_MODO, AppsEscolhaActivity.MODO_VISITA))
    }, lp())
    secaoHospede(c)
}

/**
 * Modo hóspede (degrau 2, 16/11/2026, casa de aluguel): ModoHospede.kt. Ligar é livre; desligar pede o PIN. A saída
 * e a hora mudam com OK (ciclos curtos, sem teclado); as regras da casa abrem um campo de texto.
 */
internal fun ConfigLauncherActivity.secaoHospede(c: LinearLayout) {
    secao(c, getString(R.string.hos_titulo))
    lateinit var chave: LinhaCfg
    chave = linha(getString(R.string.hos_titulo), getString(R.string.hos_det), chave = ModoHospede.ativo(this)) {
        if (ModoHospede.ativo(this)) ModoHospede.desligarComPin(this) { recarregarAba() }
        else if (ModoHospede.ligar(this)) recarregarAba()
        else android.widget.Toast.makeText(this, getString(R.string.emp_sem_pin), android.widget.Toast.LENGTH_LONG).show()   // sem PIN o modo trancaria a TV
    }
    c.addView(chave, lp())
    lateinit var linhaSaida: LinhaCfg
    linhaSaida = linha(getString(R.string.hos_saida), getString(R.string.hos_saida_det), valor = ModoHospede.textoSaida(this)) {
        ModoHospede.proximaSaida(this); linhaSaida.valor(ModoHospede.textoSaida(this))
    }
    c.addView(linhaSaida, lp())
    lateinit var linhaHora: LinhaCfg
    linhaHora = linha(getString(R.string.hos_hora), "", valor = br.paulo.tvlauncher.TimeText.hourMinute(ModoHospede.hora(this), 0)) {
        ModoHospede.proximaHora(this)
        linhaHora.valor(br.paulo.tvlauncher.TimeText.hourMinute(ModoHospede.hora(this), 0)); linhaSaida.valor(ModoHospede.textoSaida(this))
    }
    c.addView(linhaHora, lp())
    c.addView(linha(getString(R.string.hos_regras), ModoHospede.regras(this).ifBlank { getString(R.string.hos_regras_vazio) }, seta = true) {
        pedirRegrasHospede()
    }, lp())
    // Degrau 3: limpeza total = todos os apps da TV (menos os que mantêm a TV funcionando). Ligar desfaz a lista escolhida.
    lateinit var linhaTotal: LinhaCfg
    linhaTotal = linha(getString(R.string.hos_total), getString(R.string.hos_total_det), chave = ModoHospede.total(this)) {
        val novo = !ModoHospede.total(this)
        ModoHospede.definirTotal(this, novo)
        linhaTotal.ligado(novo)
    }
    c.addView(linhaTotal, lp())
    c.addView(linhaCelular(getString(R.string.hos_apps), getString(R.string.hos_apps_det), DestinoPainel.APPS_ESCOLHA) {
        reconstruirAoVoltar = true
        startActivity(Intent(this, AppsEscolhaActivity::class.java).putExtra(AppsEscolhaActivity.EXTRA_MODO, AppsEscolhaActivity.MODO_HOSPEDE))
    }, lp())
    lateinit var linhaEncerrar: LinhaCfg
    linhaEncerrar = linha(getString(R.string.hos_encerrar), ModoHospede.ultimaLimpeza(this)?.let { getString(R.string.hos_ultima, it) }
        ?: getString(R.string.hos_encerrar_det), seta = true) {
        CaixaTv(this).setTitle(getString(R.string.hos_encerrar)).setMessage(getString(R.string.hos_encerrar_pergunta))
            .setNegativeButton(getString(R.string.cl_cancelar), null)
            .setPositiveButton(getString(R.string.hos_encerrar_sim)) { _, _ ->
                linhaEncerrar.detalhe(getString(R.string.hos_limpando))
                val app = applicationContext
                Fundo.rodar("hospede-encerrar") {
                    val r = ModoHospede.encerrarEstadia(app)
                    runOnUiThread { if (!isDestroyed) { linhaEncerrar.detalhe(r); linhaSaida.valor(ModoHospede.textoSaida(this)) } }
                }
            }.show().getButton(android.content.DialogInterface.BUTTON_NEGATIVE)?.requestFocus()
    }
    c.addView(linhaEncerrar, lp())
}

/** As regras da casa (até 600 letras), mostradas nas boas-vindas do hóspede. */
internal fun ConfigLauncherActivity.pedirRegrasHospede() {
    val campo = android.widget.EditText(this).apply {
        setText(ModoHospede.regras(this@pedirRegrasHospede)); hint = getString(R.string.hos_regras_dica)
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        minLines = 3; maxLines = 6
        filters = arrayOf(android.text.InputFilter.LengthFilter(600))
    }
    CaixaTv(this).setTitle(getString(R.string.hos_regras)).setView(FrameLayout(this).apply { setPaddingRelative(dp(20), dp(8), dp(20), 0); addView(campo) })
        .setNegativeButton(getString(R.string.cl_cancelar), null)
        .setPositiveButton("OK") { _, _ -> ModoHospede.definirRegras(this, campo.text.toString()); recarregarAba() }
        .show()
}
