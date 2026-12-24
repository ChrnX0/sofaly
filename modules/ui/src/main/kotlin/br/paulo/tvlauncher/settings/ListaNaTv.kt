package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.dp
import android.app.Activity
import android.app.Dialog
import android.text.InputFilter
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R

/**
 * Peças das caixas que trazem para a TV o que antes só se editava no painel web (Mural, criar Cenas; Paulo, 14/12/2026:
 * "nada o que eu faça no celular pode faltar na TV"). Uma lista de opções grandes, navegável no D-pad, e um campo de
 * texto; o mesmo jeito de [br.paulo.tvlauncher.AgendaFamiliaActivity] escolher. Valem para qualquer Activity, por isso
 * ficam fora da ConfigLauncherActivity (CenasActivity também usa).
 */
internal class OpcaoTv(val titulo: String, val detalhe: String? = null, val acao: () -> Unit)

/**
 * Lista de [opcoes] numa caixa; OK numa opção fecha a caixa e roda a ação dela. [neutro] = botão a mais (por exemplo
 * "Ajustar no celular"). [foco] = opção que recebe o foco ao abrir.
 */
internal fun Activity.listaNaTv(
    titulo: String,
    opcoes: List<OpcaoTv>,
    mensagem: String? = null,
    neutro: Pair<String, () -> Unit>? = null,
    foco: Int = 0,
): Dialog {
    val lista = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(0, Estilo.dp(context, 8), 0, 0)
    }
    var caixa: Dialog? = null
    opcoes.forEach { o ->
        lista.addView(Estilo.linhaOpcao(this, o.titulo, o.detalhe).apply {
            setOnClickListener { caixa?.dismiss(); o.acao() }
        }, LinearLayout.LayoutParams(-1, -2))
    }
    // Lista longa não empurra os botões para fora da tela: a rolagem fica com no máximo ~metade da altura (menos quando há
    // frase em cima). O teto é pela altura, não pela contagem: 5 opções com explicação já passavam dos 540 dp (21/12/2026).
    val alturaMax = (resources.displayMetrics.heightPixels * (if (mensagem != null) 0.45f else 0.55f)).toInt()
    val corpo = object : ScrollView(this) {
        override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(alturaMax, MeasureSpec.AT_MOST))
    }.apply { addView(lista); isVerticalScrollBarEnabled = false }
    val b = CaixaTv(this).setTitle(titulo).setView(corpo).setNegativeButton(getString(R.string.cl_cancelar), null)
    if (mensagem != null) b.setMessage(mensagem)
    if (neutro != null) b.setNeutralButton(neutro.first) { _, _ -> neutro.second() }
    val c = b.create()
    caixa = c
    c.setOnShowListener { lista.getChildAt(foco.coerceIn(0, (opcoes.size - 1).coerceAtLeast(0)))?.requestFocus() }
    c.show()
    return c
}

/**
 * Campo de texto numa caixa. [aoSalvar] recebe o texto sem espaços nas pontas; vazio não salva, a não ser com [vazio]
 * (campo que se apaga deixando em branco). [senha] = chave ou senha: aparece em bolinhas.
 */
internal fun Activity.textoNaTv(
    titulo: String,
    dica: String,
    inicial: String? = null,
    max: Int = 60,
    numero: Boolean = false,
    /** Com [numero]: aceita centavos, com ponto ou vírgula (o teclado em português mostra vírgula). */
    decimal: Boolean = false,
    endereco: Boolean = false,
    senha: Boolean = false,
    vazio: Boolean = false,
    aoSalvar: (String) -> Unit,
) {
    val campo = EditText(this).apply {
        hint = dica
        contentDescription = dica // o leitor de tela diz o nome do campo (SenhaTemNomeTest)
        setSingleLine()
        filters = arrayOf(InputFilter.LengthFilter(max))
        inputType = when {
            senha -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            numero -> InputType.TYPE_CLASS_NUMBER
            endereco -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI   // sem maiúscula nem corretor
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        if (numero && decimal) {
            keyListener = DigitsKeyListener.getInstance("0123456789.,")
            setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)   // o teclado numérico
        }
        if (inicial != null) { setText(inicial); setSelection(inicial.length.coerceAtMost(max)) }
    }
    val corpo = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(dp(24), dp(8), dp(24), 0)
        addView(campo)
    }
    CaixaTv(this)
        .setTitle(titulo)
        .setView(corpo)
        .setPositiveButton(getString(R.string.rot_salvar)) { _, _ ->
            val t = campo.text.toString().trim()
            if (vazio || t.isNotEmpty()) aoSalvar(t)
        }
        .setNegativeButton(getString(R.string.cl_cancelar), null)
        .show()
    campo.requestFocus()
}
