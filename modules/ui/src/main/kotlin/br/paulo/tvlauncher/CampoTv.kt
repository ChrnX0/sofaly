package br.paulo.tvlauncher

import android.content.DialogInterface
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText

/**
 * Campos de texto nas perguntas. Quem liga é a própria [CaixaTv], em toda caixa que tem campo e botão de ação
 * (22/12/2026): antes cada tela tinha de lembrar de chamar isto, e as que esqueceram mandavam o Enter para "Cancelar".
 */
internal object CampoTv {
    /**
     * Enter (ou "OK"/"Concluído" do teclado da TV) num campo = ir para o próximo campo; no último = apertar o botão de
     * ação. Visto na TV 17/11/2026: sem isto o Enter só passava o foco adiante, e ele caía em Cancelar (o primeiro botão).
     * Quem precisa de outra regra põe o próprio listener no campo depois do create(): o último a chegar vale.
     */
    fun enterConfirma(campos: List<EditText>, d: CaixaTv.Janela) {
        val deUmaLinha = campos.filterNot(::variasLinhas)   // onde Enter é quebra de linha, ele continua sendo
        deUmaLinha.forEachIndexed { i, campo ->
            // Só escolhe a tecla do teclado se a tela não escolheu (a busca usa a lupa, IME_ACTION_SEARCH).
            if (campo.imeOptions and EditorInfo.IME_MASK_ACTION == EditorInfo.IME_ACTION_UNSPECIFIED) {
                val acao = if (i < deUmaLinha.lastIndex) EditorInfo.IME_ACTION_NEXT else EditorInfo.IME_ACTION_DONE
                campo.imeOptions = campo.imeOptions or acao
            }
            val seguir = {
                val proximo = deUmaLinha.drop(i + 1).firstOrNull { it.visibility == View.VISIBLE && it.isEnabled }
                if (proximo != null) proximo.requestFocus() else d.getButton(DialogInterface.BUTTON_POSITIVE)?.performClick()
                true
            }
            campo.setOnEditorActionListener { _, _, _ -> seguir() }
            campo.setOnKeyListener { _, tecla, e ->
                // A descida também é nossa: solta, ela andaria com o foco para o botão de baixo antes da subida chegar.
                if (tecla != KeyEvent.KEYCODE_ENTER && tecla != KeyEvent.KEYCODE_NUMPAD_ENTER) false
                else { if (e.action == KeyEvent.ACTION_UP) seguir(); true }
            }
        }
    }

    private fun variasLinhas(c: EditText) = c.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
        c.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
}
