package br.paulo.tvlauncher.family

import android.app.Activity
import android.content.Context
import android.util.TypedValue
import android.widget.Toast
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.input.TeclaDoControle
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PinSeguro

/**
 * Pede o PIN do painel numa tela qualquer e roda [aoAcertar] se acertar (15/11/2026, pedidos de poder emprestado:
 * PedidoShizukuActivity e PedidoDhizukuActivity). A espera crescente é a mesma das Configurações (TentativasPin, prefs
 * "config_pin"): errar aqui conta lá. A conferência (PBKDF2, lenta) roda fora da thread da tela.
 * Sem PIN definido não dá para liberar poder: avisa onde definir e não roda nada.
 *
 * [soControle] (02/12/2026, lending-F1): o OK que confirma tem de vir de um controle de verdade (TeclaDoControle). Um app
 * com o shell emprestado injeta `input text` + Enter e, sabendo o PIN, se aprovava sozinho; tecla injetada e clique de
 * acessibilidade não confirmam. O "Concluído" do teclado na tela não dá para provar de onde veio: ele só leva o foco ao OK.
 */
object PinNaTela {
    /** [aoCancelar]: o diálogo fechou sem acertar (Cancelar, BACK, PIN errado ou sem PIN definido). */
    fun pedir(tela: Activity, titulo: String, aoCancelar: (() -> Unit)? = null, soControle: Boolean = false, aoAcertar: () -> Unit) {
        var acertou = false
        fun aviso(t: String) = Toast.makeText(tela, t, Toast.LENGTH_LONG).show()
        if (!PainelArmazem.temPin(tela)) { aviso(tela.getString(R.string.emp_sem_pin)); aoCancelar?.invoke(); return }
        val espera = PinCounter.waitMs(tela, Prefs.CONFIG_PIN)
        if (espera > 0) { aviso(tela.getString(R.string.player_pin_espere, TentativasPin.minutos(espera))); aoCancelar?.invoke(); return }
        val dp = { v: Int -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), tela.resources.displayMetrics).toInt() }
        val campo = android.widget.EditText(tela).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(android.text.InputFilter.LengthFilter(PinSeguro.MAX_DIGITOS))
            setSingleLine()
            // O título é o que vai ser liberado (ex.: o nome do add-on); a dica diz o que digitar (visto na Sala em 19/11/2026).
            hint = tela.getString(R.string.player_pin_titulo)
            contentDescription = hint   // PIN não é lido: o leitor de tela diz o nome do campo
        }
        fun conferir(pin: String) = Fundo.rodar("pin-na-tela") {
            val pinCerto = PainelArmazem.conferirPin(tela, pin)
            // Só o PIN dos pais vale aqui. Grava antes de voltar à tela: fechar logo depois de errar não apaga o erro.
            // null = a espera começou depois que a caixa abriu: nenhum PIN vale (nem o certo), e o aviso diz quanto falta.
            val certo = PinCounter.checked(tela, Prefs.CONFIG_PIN, parents = pinCerto, family = false) != null && pinCerto
            tela.runOnUiThread {
                if (tela.isDestroyed || tela.isFinishing) return@runOnUiThread
                if (certo) { acertou = true; aoAcertar() }
                else {
                    val falta = PinCounter.waitMs(tela, Prefs.CONFIG_PIN)
                    aviso(if (falta > 0) tela.getString(R.string.player_pin_espere, TentativasPin.minutos(falta)) else tela.getString(R.string.player_pin_errado))
                    aoCancelar?.invoke()
                }
            }
        }
        val d = CaixaTv(tela)
            .setTitle(titulo)
            .setView(android.widget.FrameLayout(tela).apply { setPaddingRelative(dp(20), dp(8), dp(20), 0); addView(campo) })
            .setPositiveButton(tela.getString(android.R.string.ok)) { _, _ -> conferir(campo.text.toString()) }
            .setNegativeButton(tela.getString(R.string.cl_cancelar)) { _, _ -> aoCancelar?.invoke() }
            .enterConfirma(!soControle)   // só o OK do controle físico confirma; o Enter do teclado só leva o foco a ele
            .create()
        d.setOnCancelListener { if (!acertou) aoCancelar?.invoke() }   // BACK
        val ok = d.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
        val controle = if (soControle) TeclaDoControle() else null
        if (controle != null) {
            // O listener do Dialog vê a tecla ANTES do botão; o clique do OK acontece dentro da mesma entrega (síncrono)
            // e o post apaga a marca logo depois, então um clique que não veio de tecla física encontra a marca apagada.
            var okFisico = false
            d.setOnKeyListener { _, _, e ->
                okFisico = controle.okFisico(e)
                d.window?.decorView?.post { okFisico = false }
                false
            }
            ok?.setOnClickListener {
                if (!okFisico) { aviso(tela.getString(R.string.emp_so_controle)); return@setOnClickListener }
                d.dismiss(); conferir(campo.text.toString())
            }
        }
        campo.setOnEditorActionListener { v, acao, _ ->
            if (acao == android.view.inputmethod.EditorInfo.IME_ACTION_DONE || acao == android.view.inputmethod.EditorInfo.IME_ACTION_GO) {
                if (controle != null) {
                    (tela.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                        ?.hideSoftInputFromWindow(v.windowToken, 0)
                    ok?.requestFocus()
                } else { d.dismiss(); conferir(campo.text.toString()) }
                true
            } else false
        }
        d.setOnShowListener { campo.requestFocus() }
        d.show()
    }
}
