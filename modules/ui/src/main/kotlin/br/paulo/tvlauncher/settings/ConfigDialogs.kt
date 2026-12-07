package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Rtl
import br.paulo.tvlauncher.ConfigLauncherActivity.LinhaCfg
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
        .setNegativeButton(getString(R.string.cl_cancelar), null)
        .show()
    cep.requestFocus()
}

/** O QR do "Compartilhar visual": cartão por cima, com o link curto embaixo para quem não tem leitor de QR. */
internal fun ConfigLauncherActivity.mostrarQrVisual() {
    val link = VisualCodigoTv.link(this)
    val d = br.paulo.tvlauncher.JanelaTv(this)
    val fechar = Estilo.botao(this, getString(R.string.vq_fechar)).apply { setOnClickListener { d.dismiss() } }
    val qr = android.widget.ImageView(this).apply {
        setImageBitmap(runCatching { QrCodigo.bitmap(link, dp(280)) }.getOrNull())
    }
    val tela = Estilo.dialogo(this, null, getString(R.string.vq_titulo), getString(R.string.vq_texto), listOf(fechar), faixa = false)
    // o QR entra no cartão antes do título (o cartão é o 1º filho do véu)
    (tela.getChildAt(0) as android.widget.LinearLayout).addView(qr, 0,
        android.widget.LinearLayout.LayoutParams(dp(280), dp(280)).apply { bottomMargin = dp(16) })
    Estilo.vestir(d, tela)
    d.show()
    fechar.requestFocus()
}
