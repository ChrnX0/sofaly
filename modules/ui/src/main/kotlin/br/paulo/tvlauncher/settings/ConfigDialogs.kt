package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.recreateOnce
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Rtl
import br.paulo.tvlauncher.LinhaCfg
import android.widget.FrameLayout
import android.widget.LinearLayout
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.panel.PinSeguro
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.settings.VisualCodigoTv
import br.paulo.tvlauncher.weather.LocalClima


private const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT

/** Os pedidos das Configurações: PIN novo, PIN para confirmar, endereço e o QR do visual (refatoração G, 03/12/2026). Só mudou de arquivo: são extensões da ConfigLauncherActivity. */

/**
 * Novo PIN, digitado duas vezes. [linhaAviso] recebe os erros (null = aviso na tela). [aoGravar] roda depois de gravar.
 * Definir o PIN já liga o painel (é para isso que se define) e derruba as sessões antigas.
 */
internal fun ConfigLauncherActivity.definirNovoPin(linhaAviso: LinhaCfg?, aoGravar: () -> Unit) {
    fun avisar(t: String) { if (linhaAviso != null) linhaAviso.detalhe(t) else aviso(t) }
    pedirPin(getString(R.string.cl_novo_pin, PinSeguro.MIN_DIGITOS, PinSeguro.MAX_DIGITOS)) { pin ->
        if (!PinSeguro.valido(pin)) { avisar(getString(R.string.cl_pin_invalido, PinSeguro.MIN_DIGITOS, PinSeguro.MAX_DIGITOS)); return@pedirPin }
        pedirPin(getString(R.string.cl_pin_de_novo)) { pin2 ->
            if (pin2 != pin) { avisar(getString(R.string.cl_pin_nao_bateu)); return@pedirPin }
            avisar(getString(R.string.cl_gravando))
            // PBKDF2 com 100 mil voltas leva um tempo num ARMv7: fora da thread da tela.
            trabalho.execute {
                PainelArmazem.definirPin(this, pin)
                ui.post {
                    if (isDestroyed) return@post
                    PainelArmazem.definirLigado(this, true)
                    PainelWeb.pinTrocado(this)
                    pinValidoAte = System.currentTimeMillis() + ConfigLauncherActivity.PIN_VALE_MS
                    avisar(getString(R.string.cl_pin_definido))
                    aoGravar()
                }
            }
        }
    }
}

/**
 * Caixa para digitar o PIN com o teclado da TV (só números, escondido). [aoConfirmar] recebe o texto digitado.
 * AlertDialog do próprio Android: o controle remoto já sabe navegar nele (OK confirma, Voltar cancela).
 */
internal fun ConfigLauncherActivity.pedirPin(titulo: String, aoConfirmar: (String) -> Unit) {
    val campo = android.widget.EditText(this).apply {
        inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        filters = arrayOf(android.text.InputFilter.LengthFilter(PinSeguro.MAX_DIGITOS))
        setSingleLine()
        contentDescription = titulo   // PIN não é lido: o leitor de tela diz o que se pede
    }
    val moldura = FrameLayout(this).apply { setPaddingRelative(dp(20), dp(8), dp(20), 0); addView(campo) }
    val d = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(titulo)
        .setView(moldura)
        .setPositiveButton("OK") { _, _ -> aoConfirmar(campo.text.toString()) }
        .setNegativeButton(getString(R.string.cl_cancelar), null)
        .create()
    // "Concluído" do teclado da TV já confirma, sem ter de descer até o botão.
    campo.setOnEditorActionListener { _, acao, _ ->
        if (acao == android.view.inputmethod.EditorInfo.IME_ACTION_DONE || acao == android.view.inputmethod.EditorInfo.IME_ACTION_GO) {
            d.dismiss(); aoConfirmar(campo.text.toString()); true
        } else false
    }
    d.setOnShowListener { campo.requestFocus() }
    d.show()
}

/**
 * Um número inteiro com o teclado numérico da TV (AlertDialog: OK confirma, Voltar cancela). Vazio = 0. [aoConfirmar]
 * recebe null quando o texto não é número; quem chama confere a faixa (a mensagem diz de 0 a [max]).
 */
internal fun ConfigLauncherActivity.pedirNumero(titulo: String, atual: Int, max: Int, aoConfirmar: (Int?) -> Unit) {
    val campo = android.widget.EditText(this).apply {
        inputType = android.text.InputType.TYPE_CLASS_NUMBER
        filters = arrayOf(android.text.InputFilter.LengthFilter(max.toString().length))
        setSingleLine(); if (atual > 0) setText(atual.toString())
        contentDescription = titulo
    }
    val moldura = FrameLayout(this).apply { setPaddingRelative(dp(20), dp(8), dp(20), 0); addView(campo) }
    fun valor() = campo.text.toString().trim().let { if (it.isEmpty()) 0 else it.toIntOrNull() }
    val d = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(titulo)
        .setMessage(getString(R.string.energy_range, max))
        .setView(moldura)
        .setPositiveButton("OK") { _, _ -> aoConfirmar(valor()) }
        .setNegativeButton(getString(R.string.cl_cancelar), null)
        .create()
    campo.setOnEditorActionListener { _, acao, _ ->
        if (acao == android.view.inputmethod.EditorInfo.IME_ACTION_DONE || acao == android.view.inputmethod.EditorInfo.IME_ACTION_GO) {
            d.dismiss(); aoConfirmar(valor()); true
        } else false
    }
    d.setOnShowListener { campo.setSelection(campo.text.length); campo.requestFocus() }
    d.show()
}

/** CEP e número com o teclado numérico da TV (AlertDialog: OK confirma, Voltar cancela). CEP vazio apaga o endereço. */
internal fun ConfigLauncherActivity.pedirEndereco(aoConfirmar: (String, String) -> Unit) {
    val atual = LocalClima.ler(this)
    fun campo(dica: String, max: Int, valor: String) = android.widget.EditText(this).apply {
        inputType = android.text.InputType.TYPE_CLASS_NUMBER
        filters = arrayOf(android.text.InputFilter.LengthFilter(max))
        hint = dica; setText(valor); setSingleLine()
    }
    val cep = campo(getString(R.string.cl_cep), 8, atual?.cep.orEmpty())
    val numero = campo(getString(R.string.cl_numero_casa), 6, atual?.numero.orEmpty())
    val caixa = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(48, 16, 48, 0)
        addView(cep); addView(numero)
    }
    CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(getString(R.string.cl_end_clima))
        .setView(caixa)
        .setPositiveButton("OK") { _, _ ->
            if (cep.text.isBlank()) { LocalClima.limpar(this); recarregarAba() }
            else aoConfirmar(cep.text.toString(), numero.text.toString())
        }
        .setNeutralButton(getString(R.string.tvp_cidade)) { _, _ -> pedirCidade() }
        .setNegativeButton(getString(R.string.cl_cancelar), null)
        .show()
    cep.requestFocus()
}

/** Clima pela cidade, para quem mora fora do Brasil (CEP não existe lá). O mesmo caminho do painel. */
private fun ConfigLauncherActivity.pedirCidade() {
    val titulo = getString(R.string.cl_end_clima)
    textoNaTv(titulo, getString(R.string.tvp_cidade_dica), max = 80) { cidade ->
        gravarNaTv(titulo, depois = { recarregarAba() }) { c ->
            LocalClima.definirPorCidade(c, cidade).fold({
                PainelArmazem.registrar(c, REGISTRO_TV, "clima: cidade \"${it.nome}\"", "ok")
                null
            }, { getString(R.string.tvp_cidade_nao) })
        }
    }
}

/** Reinicia a TV inteira: confirma e, com PIN definido, pede o PIN, como no painel. */
internal fun ConfigLauncherActivity.reiniciarNaTv() {
    val titulo = getString(R.string.cf_reiniciar)
    confirmarNaTv(titulo, getString(R.string.tvp_reiniciar_det), titulo) {
        comPinNaTv {
            gravarNaTv(titulo) { c ->
                PainelArmazem.registrar(c, REGISTRO_TV, "reiniciar a TV", "pedido")
                if (br.paulo.tvlauncher.TvOwner.reboot(c) == null) null else getString(R.string.cl_vpn_precisa_dono)
            }
        }
    }
}

/** Aplica o visual de outra TV pelo código (ou o link) que ela mostra. */
private fun ConfigLauncherActivity.visualDeOutraTv() {
    val titulo = getString(R.string.tvp_visual)
    val app = applicationContext
    textoNaTv(titulo, getString(R.string.tvp_visual_codigo), max = 2000, endereco = true) { codigo ->
        // Como no painel, aplicar é fora da tela; null = o código não vale nada.
        foraDaTela({ VisualCodigoTv.aplicar(app, codigo)?.also { PainelArmazem.registrar(app, REGISTRO_TV, "visual aplicado", it.joinToString(", ")) } }) { feito ->
            if (feito == null) aviso(getString(R.string.tvp_codigo_invalido)) else recreateOnce()
        }
    }
}

/** Lado do QR do visual, em dp: com o código embaixo, 280 não caberia na altura da tela (540). */
private const val QR_VISUAL = 232

/** O QR do "Compartilhar visual" (para o celular) e, embaixo, o código curto para digitar em "Visual de outra TV" (TV não lê QR). */
internal fun ConfigLauncherActivity.mostrarQrVisual() {
    val link = VisualCodigoTv.link(this)
    val d = br.paulo.tvlauncher.JanelaTv(this)
    val fechar = Estilo.botao(this, getString(R.string.vq_fechar)).apply { setOnClickListener { d.dismiss() } }
    val outra = Estilo.botao(this, getString(R.string.tvp_visual), primario = false).apply { setOnClickListener { d.dismiss(); visualDeOutraTv() } }
    val qr = android.widget.ImageView(this).apply {
        setImageBitmap(runCatching { QrCodigo.bitmap(link, dp(QR_VISUAL)) }.getOrNull())
    }
    val tela = Estilo.dialogo(this, null, getString(R.string.vq_titulo), getString(R.string.vq_texto), listOf(fechar, outra), faixa = false)
    // o QR entra no cartão antes do título (o cartão é o 1º filho do véu)
    val cartao = tela.getChildAt(0) as android.widget.LinearLayout
    cartao.addView(qr, 0, android.widget.LinearLayout.LayoutParams(dp(QR_VISUAL), dp(QR_VISUAL)).apply { bottomMargin = dp(16) })
    // Os sinais em volta do código (U+2066/U+2069) o mantêm da esquerda para a direita também em árabe.
    val codigo = getString(R.string.tvp_visual_codigo) + ":  \u2066" + VisualCodigoTv.curto(this) + "\u2069"
    // Entre o texto e os botões (os botões são o último filho do cartão).
    cartao.addView(Estilo.texto(this, Estilo.Papel.TITULO, codigo).apply { textSize = 22f; gravity = android.view.Gravity.CENTER },
        cartao.childCount - 1, android.widget.LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })
    Estilo.vestir(d, tela)
    d.show()
    fechar.requestFocus()
}
