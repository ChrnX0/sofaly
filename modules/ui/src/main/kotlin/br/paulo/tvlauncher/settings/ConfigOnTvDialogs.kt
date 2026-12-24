package br.paulo.tvlauncher.settings

import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.LembretesTv
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.Unifi
import br.paulo.tvlauncher.network.UnifiArmazem
import br.paulo.tvlauncher.network.UnifiCliente
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.resources.R
import java.text.DateFormat
import java.util.Date

/**
 * O que antes só se ajustava no painel web, agora também na TV (Paulo, 14/12/2026: "nada o que eu faça no celular pode
 * faltar na TV"; o celular é só um facilitador). Cada caixa grava pelo MESMO caminho do painel (CasaHA.configurar,
 * LembretesTv.definirPalavras, UnifiArmazem) e tem o botão "Ajustar no celular", que abre o QR da mesma página do painel
 * para quem prefere digitar um token longo no telefone.
 * Token e chave pedem o PIN do painel (quando existe) e nunca aparecem: o campo é de senha e a chave só mostra o final.
 */

private fun ConfigLauncherActivity.campo(dica: String, texto: String? = null, senha: Boolean = false): EditText =
    EditText(this).apply {
        hint = dica
        contentDescription = dica // o leitor de tela diz o nome do campo (SenhaTemNomeTest)
        setSingleLine()
        if (texto != null) setText(texto)
        inputType = InputType.TYPE_CLASS_TEXT or
            (if (senha) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
    }

private fun ConfigLauncherActivity.caixaDeCampos(vararg campos: EditText): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(dp(24), dp(8), dp(24), 0)
        campos.forEach { addView(it) }
    }

/** Home Assistant. Sem ele configurado, vai direto ao endereço; com ele, a lista com os sensores e o "Esquecer". */
internal fun ConfigLauncherActivity.casaNaTv() {
    pedirPinParental(getString(R.string.cl_pin_painel)) { if (CasaHA.configurado(this)) casaOpcoesNaTv() else casaEndereco() }
}

/** Endereço e token. Token vazio com um já salvo = troca só o endereço. Quem chama já pediu o PIN. */
internal fun ConfigLauncherActivity.casaEndereco() {
    val titulo = getString(R.string.tvc_casa_titulo)
    val temToken = CasaHA.temToken(this)
    val end = campo(getString(R.string.tvc_endereco_dica), CasaHA.endereco(this))
    val tok = campo(getString(if (temToken) R.string.tvc_token_manter else R.string.tvc_token_dica), senha = true)
    CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(titulo)
        .setView(caixaDeCampos(end, tok))
        .setPositiveButton("OK") { _, _ ->
            val e = end.text.toString().trim()
            val t = tok.text.toString().trim()
            leitura.execute {
                val erro = if (t.isEmpty() && temToken) CasaHA.trocarEndereco(this, e) else CasaHA.configurar(this, e, t)
                ui.post { if (!isDestroyed) { aviso(erro ?: getString(R.string.tvc_salvo)); recarregarAba() } }
            }
        }
        .setNeutralButton(getString(R.string.cfg_no_celular)) { _, _ -> abrirQrPainel(DestinoPainel.CASA, titulo) }
        .setNegativeButton(getString(R.string.cl_cancelar), null)
        .show()
    end.requestFocus()
}

/** "Meu time": as palavras que viram lembrete quando aparecem na guia. Vazio apaga todas. */
internal fun ConfigLauncherActivity.timeNaTv() {
    val titulo = getString(R.string.tvc_time_titulo)
    val palavras = campo(getString(R.string.tvc_time_dica), LembretesTv.palavras(this).joinToString(", "))
    CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(titulo)
        .setMessage(getString(R.string.qrd_time_det))
        .setView(caixaDeCampos(palavras))
        .setPositiveButton("OK") { _, _ ->
            val t = palavras.text.toString()
            leitura.execute {
                LembretesTv.definirPalavras(this, t)
                ui.post { if (!isDestroyed) aviso(getString(R.string.tvc_salvo)) }
            }
        }
        .setNeutralButton(getString(R.string.cfg_no_celular)) { _, _ -> abrirQrPainel(DestinoPainel.TIME, titulo) }
        .setNegativeButton(getString(R.string.cl_cancelar), null)
        .show()
    palavras.requestFocus()
}

/**
 * Roteador UniFi, na mesma ordem do painel: endereço → chave → confirmar o certificado → ligar.
 * Mesmas regras do painel (PanelRemote.roteadorConfig): trocar o endereço esquece o certificado; a chave exige o endereço;
 * chave vazia apaga. Cada passo fecha e reabre a caixa para mostrar o estado novo.
 */
internal fun ConfigLauncherActivity.roteadorNaTv() {
    pedirPinParental(getString(R.string.cl_pin_painel)) { caixaRoteador() }
}

private fun ConfigLauncherActivity.caixaRoteador() {
    val titulo = getString(R.string.tvc_roteador_titulo)
    val nada = getString(R.string.tvc_nao_definido)
    val corpo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val janela = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(titulo)
        .setView(corpo)
        .setNeutralButton(getString(R.string.cfg_no_celular)) { _, _ -> abrirQrPainel(DestinoPainel.ROTEADOR, titulo) }
        .setNegativeButton(getString(R.string.cl_cancelar), null)
        .create()
    fun depois(acao: () -> Unit) { janela.dismiss(); acao() }
    corpo.addView(linha(getString(R.string.tvc_un_endereco), UnifiArmazem.endereco(this) ?: nada, seta = true) {
        depois { roteadorEndereco() }
    })
    corpo.addView(linha(getString(R.string.tvc_un_chave), UnifiArmazem.finalDaChave(this) ?: nada, seta = true) {
        depois { roteadorChave() }
    })
    corpo.addView(linha(getString(R.string.tvc_un_cert),
        if (UnifiArmazem.certificado(this) != null) getString(R.string.tvc_confirmado) else nada, seta = true) {
        depois { roteadorCertificado() }
    })
    corpo.addView(linha(getString(R.string.tvc_un_ligado), getString(R.string.tvc_roteador_det), chave = UnifiArmazem.ligado(this)) {
        UnifiArmazem.definirLigado(this, !UnifiArmazem.ligado(this)); UnifiCliente.limparCache(); depois { caixaRoteador() }
    })
    corpo.addView(linha(getString(R.string.tvc_un_aviso), "", chave = UnifiArmazem.avisoNovos(this)) {
        UnifiArmazem.definirAvisoNovos(this, !UnifiArmazem.avisoNovos(this)); depois { caixaRoteador() }
    })
    // Só com um roteador guardado há o que esquecer (21/12/2026; antes só no painel).
    if (UnifiArmazem.endereco(this) != null) corpo.addView(linha(getString(R.string.tvp_roteador_esquecer), "", seta = true) {
        depois {
            confirmarNaTv(getString(R.string.tvp_roteador_esquecer_p), getString(R.string.tvp_roteador_esquecer_det), getString(R.string.tvp_esquecer), { caixaRoteador() }) {
                gravarNaTv(titulo, depois = { recarregarAba() }) { c -> UnifiArmazem.esquecer(c); UnifiCliente.limparCache(); null }
            }
        }
    })
    janela.show()
}

private fun ConfigLauncherActivity.roteadorEndereco() {
    val end = campo(getString(R.string.tvc_un_endereco_dica), UnifiArmazem.endereco(this))
    CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(getString(R.string.tvc_un_endereco))
        .setView(caixaDeCampos(end))
        .setPositiveButton("OK") { _, _ ->
            val e = Unifi.enderecoValido(end.text.toString())
            if (e == null) { aviso(getString(R.string.tvc_un_endereco_err)); caixaRoteador() }
            else leitura.execute {
                // Gravar usa commit() (disco): fora da thread da tela, como casaNaTv/timeNaTv.
                if (e != UnifiArmazem.endereco(this)) UnifiArmazem.definirEndereco(this, e)   // apaga chave e certificado, como no painel
                UnifiCliente.limparCache()
                ui.post { if (!isDestroyed) caixaRoteador() }
            }
        }
        .setNegativeButton(getString(R.string.cl_cancelar)) { _, _ -> caixaRoteador() }
        .show()
    end.requestFocus()
}

private fun ConfigLauncherActivity.roteadorChave() {
    if (UnifiArmazem.endereco(this) == null) { aviso(getString(R.string.tvc_un_falta_endereco)); caixaRoteador(); return }
    val chave = campo(getString(R.string.tvc_un_chave_vazia), senha = true)
    CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(getString(R.string.tvc_un_chave))
        .setView(caixaDeCampos(chave))
        .setPositiveButton("OK") { _, _ ->
            val bruta = chave.text.toString()
            val valida = Unifi.chaveValida(bruta)
            if (!bruta.isBlank() && valida == null) { aviso(getString(R.string.tvc_un_chave_err)); caixaRoteador() }
            else leitura.execute {
                // Cifrar no Keystore (binder) e gravar com commit() (disco): fora da thread da tela.
                val ok = if (bruta.isBlank()) { UnifiArmazem.definirChave(this, null); true }
                         else UnifiArmazem.definirChave(this, valida)
                if (ok) UnifiCliente.limparCache()
                ui.post { if (!isDestroyed) { if (!ok) aviso(getString(R.string.tvc_un_chave_err)); caixaRoteador() } }
            }
        }
        .setNegativeButton(getString(R.string.cl_cancelar)) { _, _ -> caixaRoteador() }
        .show()
    chave.requestFocus()
}

/** Busca o certificado fora da tela, mostra a impressão digital e só grava se a pessoa confiar. */
private fun ConfigLauncherActivity.roteadorCertificado() {
    val endereco = UnifiArmazem.endereco(this)
    if (endereco == null) { aviso(getString(R.string.tvc_un_falta_endereco)); caixaRoteador(); return }
    trabalho.execute {
        val cert = try { UnifiCliente.buscarCertificado(this, endereco) } catch (e: Exception) { null }
        ui.post {
            if (isDestroyed) return@post
            if (cert == null) { aviso(getString(R.string.tvc_un_cert_falha, endereco)); caixaRoteador(); return@post }
            val validade = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(cert.validoAte))
            CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(getString(R.string.tvc_un_cert))
                .setMessage(getString(R.string.tvc_un_cert_confirmar, cert.impressao, cert.emitidoPara, validade))
                .setPositiveButton(getString(R.string.tvc_un_confiar)) { _, _ ->
                    UnifiArmazem.definirCertificado(this, cert.impressao); UnifiCliente.limparCache(); caixaRoteador()
                }
                .setNegativeButton(getString(R.string.cl_cancelar)) { _, _ -> caixaRoteador() }
                .show()
        }
    }
}
