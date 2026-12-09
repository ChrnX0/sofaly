package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout

// Painéis da tela de mídia na rede (MidiaRedeActivity): o vidro no centro por cima da lista, o formulário padrão
// (adicionar conta e logins, em player/NetworkMediaAccounts.kt) e o campo de texto. Saiu da Activity sem mudar nada.

/** Abre um painel de vidro no centro, por cima da lista. [conteudo] recebe o cartão para preencher. */
internal fun MidiaRedeActivity.abrirPainel(largura: Int = 560, conteudo: (LinearLayout) -> Unit) {
    camada.removeAllViews()
    val cartao = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Estilo.fundo(this@abrirPainel, 0xF21E1E1E.toInt(), Estilo.RAIO, Estilo.VIDRO_BORDA)
        setPaddingRelative(dp(Estilo.E3 + 4), dp(Estilo.E3), dp(Estilo.E3 + 4), dp(Estilo.E3))
    }
    conteudo(cartao)
    soltarRecorte(cartao); cartao.clipToPadding = false   // o botão com foco cresce 8% e saía cortado (visto na TV)
    camada.addView(cartao, FrameLayout.LayoutParams(dp(largura), -2, Gravity.CENTER))
    camada.visibility = View.VISIBLE
    Estilo.entrar(cartao)
}

private fun soltarRecorte(v: View) {
    if (v is ViewGroup) { v.clipChildren = false; for (i in 0 until v.childCount) soltarRecorte(v.getChildAt(i)) }
}

/**
 * Formulário padrão: título, explicação, campos, linha de erro e dois botões. [aoConfirmar] recebe os textos e uma
 * função [fim]: fim(null) fecha o painel, fim("texto") mostra o erro e devolve o botão.
 */
internal fun MidiaRedeActivity.formulario(tituloP: String, explica: String, campos: List<MidiaRedeActivity.Campo>, rotulo: String,
                       focoInicial: Int = 0, aoConfirmar: (List<String>, (String?) -> Unit) -> Unit) {
    abrirPainel { c ->
        c.addView(Estilo.texto(this, Estilo.Papel.TITULO, tituloP).apply { textSize = 22f })
        c.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, explica).apply {
            setLineSpacing(0f, 1.2f); setPaddingRelative(0, dp(Estilo.E1), 0, dp(Estilo.E2))
        })
        val edits = campos.map { f -> campoTexto(f).also { c.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }) } }
        val erro = Estilo.texto(this, Estilo.Papel.LEGENDA).apply { setTextColor(Estilo.ERRO); visibility = View.GONE; setPaddingRelative(0, dp(4), 0, 0) }
        c.addView(erro)
        val ok = Estilo.botao(this, rotulo, primario = true)
        val cancelar = Estilo.botao(this, getString(R.string.rede_cancelar), primario = false).apply { setOnClickListener { fecharPainel() } }
        c.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPaddingRelative(0, dp(Estilo.E2), 0, 0)
            addView(cancelar); addView(ok, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(Estilo.E2) })
        })
        ok.id = View.generateViewId()
        edits.lastOrNull()?.nextFocusDownId = ok.id   // descer do último campo vai para o botão principal, não para Cancelar
        ok.setOnClickListener {
            if (!ok.isEnabled) return@setOnClickListener
            ok.isEnabled = false; ok.text = getString(R.string.rede_testando); erro.visibility = View.GONE
            aoConfirmar(edits.map { it.text.toString() }) { msg ->
                when {
                    isDestroyed -> {}
                    msg == null -> fecharPainel()
                    else -> { ok.isEnabled = true; ok.text = rotulo; erro.text = msg; erro.visibility = View.VISIBLE; ok.requestFocus() }
                }
            }
        }
        (edits.getOrNull(focoInicial) ?: ok).requestFocus()
    }
}

/** Campo de texto no sistema de design: superfície da linha; com foco, fio branco. */
internal fun MidiaRedeActivity.campoTexto(f: MidiaRedeActivity.Campo): EditText = EditText(this).apply {
    // isSingleLine troca a forma de mostrar o texto e desfazia o "senha" (a senha aparecia legível): vem ANTES do inputType.
    // Estilo.aplicar ANTES: isAllCaps = false zera a TransformationMethod, e a senha voltava a aparecer (visto na TV).
    Estilo.aplicar(this, Estilo.Papel.CORPO)
    isSingleLine = true
    inputType = when {
        f.senha -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        f.endereco -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        else -> InputType.TYPE_CLASS_TEXT
    }
    typeface = Estilo.fonte(Estilo.Papel.CORPO.peso)   // o tipo "senha" troca a fonte por monoespaçada: volta a Nunito
    imeOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_EXTRACT_UI
    hint = f.dica; setText(f.inicial)
    // Campo de senha não lê o que tem dentro: sem nome próprio o leitor de tela dizia só "campo de edição" (Revisão,
    // 02/12/2026, Jellyfin e Pasta compartilhada). Nos outros campos o leitor usa a dica e o texto digitado.
    if (f.senha) contentDescription = f.dica
    setHintTextColor(Estilo.TEXTO_3)
    setPaddingRelative(dp(Estilo.E2), dp(12), dp(Estilo.E2), dp(12))
    val normal = Estilo.fundo(context, Estilo.SUPERFICIE, Estilo.RAIO_PEQUENO + 4)
    val focado = Estilo.fundo(context, Estilo.SUPERFICIE_ALTA, Estilo.RAIO_PEQUENO + 4, Estilo.FOCO, 2)
    background = normal
    setOnFocusChangeListener { v, foco -> v.background = if (foco) focado else normal }
}
