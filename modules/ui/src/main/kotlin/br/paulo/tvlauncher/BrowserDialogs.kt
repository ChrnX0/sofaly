package br.paulo.tvlauncher

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.web.BrowserFavorites
import br.paulo.tvlauncher.web.BrowserRules
import br.paulo.tvlauncher.web.BrowserShare
import br.paulo.tvlauncher.web.BrowserSuggest
import br.paulo.tvlauncher.web.BrowserZoom

// Janelas do navegador (endereço, "Mais", tamanho da letra, favoritos, histórico, abas, mandar para o celular). Saíram de
// BrowserActivity na Refatoração G, fase 5 (08/12/2026), sem mudança visível; a página, o cursor e as abas vivas ficam lá.

internal fun BrowserActivity.pedirEndereco() {
    val campo = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; isSingleLine = true
        hint = getString(R.string.browser_open_hint)
    }
    // Sugestões do perfil (favoritos e histórico) enquanto digita: com o controle, cada letra custa (BrowserSuggest).
    val sugestoes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val moldura = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(Estilo.dp(this@pedirEndereco, 20), Estilo.dp(this@pedirEndereco, 8), Estilo.dp(this@pedirEndereco, 20), 0)
        addView(campo, LinearLayout.LayoutParams(-1, -2))
        addView(sugestoes, LinearLayout.LayoutParams(-1, -2))
    }
    var janela: CaixaTv.Janela? = null
    campo.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: android.text.Editable?) {
            sugestoes.removeAllViews()
            BrowserSuggest.sugerir(s?.toString().orEmpty(), favoritos(), historico()).forEach { g ->
                sugestoes.addView(Estilo.botao(this@pedirEndereco, g.title, false).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setOnClickListener { janela?.dismiss(); irPara(g.url) }
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@pedirEndereco, Estilo.E1) })
            }
        }
    })
    val d = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(getString(R.string.browser_open_title)).setView(moldura)
        .setPositiveButton(android.R.string.ok) { _, _ -> BrowserRules.toUrl(campo.text.toString())?.let { irPara(it) } }
        .setNegativeButton(android.R.string.cancel, null).create()
    janela = d
    d.show()
}

/** "A−  Tamanho da letra 125%  A+": muda a página aberta na hora e o site lembra a escolha (só http/https). */
internal fun BrowserActivity.linhaTamanhoDaLetra(): View {
    val url = web.url.orEmpty()
    val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    if (!BrowserRules.allowed(url)) return linha
    val rotulo = Estilo.texto(this, Estilo.Papel.LEGENDA, "").apply { gravity = Gravity.CENTER }
    fun mostrar() { rotulo.text = getString(R.string.browser_text_size, web.settings.textZoom) }
    fun mudar(maior: Boolean) {
        val novo = BrowserZoom.passo(web.settings.textZoom, maior)
        guardado.saveZoom(url, novo)
        web.settings.textZoom = novo
        mostrar()
    }
    linha.addView(Estilo.botao(this, "A−", false).apply { setOnClickListener { mudar(false) } }, LinearLayout.LayoutParams(-2, -2))
    linha.addView(rotulo, LinearLayout.LayoutParams(0, -2, 1f))
    linha.addView(Estilo.botao(this, "A+", false).apply { setOnClickListener { mudar(true) } }, LinearLayout.LayoutParams(-2, -2))
    mostrar()
    return linha
}

internal fun BrowserActivity.abrirHistorico() {
    val coluna = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(Estilo.dp(this@abrirHistorico, 20), Estilo.dp(this@abrirHistorico, 8), Estilo.dp(this@abrirHistorico, 20), 0)
    }
    var janela: CaixaTv.Janela? = null
    val lista = historico()
    if (lista.isEmpty()) {
        coluna.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.browser_history_empty)))
    } else {
        coluna.addView(Estilo.botao(this, getString(R.string.browser_history_clear)).apply {
            setOnClickListener { guardado.clearHistory(); janela?.dismiss() }
        }, LinearLayout.LayoutParams(-1, -2))
        lista.forEach { h ->
            coluna.addView(Estilo.botao(this, h.title, false).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setOnClickListener { janela?.dismiss(); irPara(h.url) }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@abrirHistorico, Estilo.E1) })
        }
    }
    val d = CaixaTv(this).setTitle(getString(R.string.browser_history)).setView(android.widget.ScrollView(this).apply { addView(coluna) })
        .setNegativeButton(android.R.string.cancel, null).create()
    janela = d
    d.show()
}

/** Tirar uma linha refaz a lista da caixa: o foco vai para a que tomou o lugar dela (o mesmo botão), não para o alto. */
private fun focarLinha(coluna: LinearLayout, i: Int) {
    val linha = coluna.getChildAt(i.coerceAtMost(coluna.childCount - 1))
    ((linha as? android.view.ViewGroup)?.let { it.getChildAt(it.childCount - 1) } ?: linha)?.requestFocus()
}

internal fun BrowserActivity.abrirAbas() {
    val coluna = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(Estilo.dp(this@abrirAbas, 20), Estilo.dp(this@abrirAbas, 8), Estilo.dp(this@abrirAbas, 20), 0)
    }
    var janela: CaixaTv.Janela? = null
    fun montar() {
        coluna.removeAllViews()
        coluna.addView(Estilo.botao(this, getString(R.string.browser_tabs_new)).apply {
            setOnClickListener { janela?.dismiss(); novaAba() }
        }, LinearLayout.LayoutParams(-1, -2))
        abas.tabs.forEach { t ->
            val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            linha.addView(Estilo.botao(this, (if (t.id == abas.activeId) "● " else "") + t.title, false).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setOnClickListener { janela?.dismiss(); trocarAba(t.id) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (abas.tabs.size > 1) linha.addView(Estilo.botao(this, "✕", false).apply {
                contentDescription = getString(R.string.browser_tabs_close)
                setOnClickListener { val i = coluna.indexOfChild(linha); fecharAba(t.id); montar(); focarLinha(coluna, i) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = Estilo.dp(this@abrirAbas, Estilo.E2) })
            coluna.addView(linha, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@abrirAbas, Estilo.E1) })
        }
    }
    montar()
    val d = CaixaTv(this).setTitle(getString(R.string.browser_tabs_title)).setView(android.widget.ScrollView(this).apply { addView(coluna) })
        .setNegativeButton(android.R.string.cancel, null).create()
    janela = d
    d.show()
}

/** O QR da página aberta: a câmera do celular abre a mesma página lá. O código é desenhado aqui, nada sai da TV. */
internal fun BrowserActivity.mandarParaCelular() {
    val texto = BrowserShare.qrText(web.url)
    if (texto == null) {
        android.widget.Toast.makeText(this, if (web.url.isNullOrBlank() || !BrowserRules.allowed(web.url.orEmpty())) R.string.browser_send_phone_none else R.string.browser_send_phone_long, android.widget.Toast.LENGTH_LONG).show()
        return
    }
    val lado = Estilo.dp(this, 260)
    val coluna = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        setPaddingRelative(Estilo.dp(this@mandarParaCelular, 20), Estilo.dp(this@mandarParaCelular, 8), Estilo.dp(this@mandarParaCelular, 20), 0)
        addView(android.widget.ImageView(this@mandarParaCelular).apply {
            setImageBitmap(runCatching { QrCodigo.bitmap(texto, lado) }.getOrNull())
        }, LinearLayout.LayoutParams(lado, lado))
        addView(Estilo.texto(this@mandarParaCelular, Estilo.Papel.LEGENDA, getString(R.string.browser_send_phone_msg, BrowserRules.siteName(texto))),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@mandarParaCelular, Estilo.E2) })
    }
    CaixaTv(this).setTitle(getString(R.string.browser_send_phone)).setView(coluna).setNegativeButton(android.R.string.ok, null).create().show()
}

/** Janela "Mais": o que não cabe na barra de cima (página inicial, modo leitura, limpar página). */
internal fun BrowserActivity.abrirMais() {
    var janela: CaixaTv.Janela? = null
    val coluna = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(Estilo.dp(this@abrirMais, 20), Estilo.dp(this@abrirMais, 8), Estilo.dp(this@abrirMais, 20), 0)
    }
    listOf(R.string.browser_home to { irPara(BrowserRules.HOME) }, R.string.browser_reader to { alternarLeitura() },
        R.string.browser_clean to { limparPagina() }).forEachIndexed { i, (rotulo, acao) ->
        coluna.addView(Estilo.botao(this, getString(rotulo)).apply { setOnClickListener { janela?.dismiss(); acao() } },
            LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = Estilo.dp(this@abrirMais, Estilo.E1) })
    }
    coluna.addView(linhaTamanhoDaLetra(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@abrirMais, Estilo.E1) })
    val d = CaixaTv(this).setTitle(getString(R.string.ad_mais)).setView(coluna).setNegativeButton(android.R.string.cancel, null).create()
    janela = d
    d.show()
}

internal fun BrowserActivity.abrirFavoritos() {
    val atual = web.url?.takeIf { BrowserRules.allowed(it) }
    val coluna = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(Estilo.dp(this@abrirFavoritos, 20), Estilo.dp(this@abrirFavoritos, 8), Estilo.dp(this@abrirFavoritos, 20), 0)
    }
    var janela: CaixaTv.Janela? = null
    fun montar() {
        coluna.removeAllViews()
        coluna.addView(Estilo.botao(this, getString(R.string.browser_history)).apply {
            setOnClickListener { janela?.dismiss(); abrirHistorico() }
        }, LinearLayout.LayoutParams(-1, -2))
        coluna.addView(Estilo.botao(this, getString(R.string.browser_send_phone)).apply {
            setOnClickListener { janela?.dismiss(); mandarParaCelular() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@abrirFavoritos, Estilo.E1) })
        val lista = favoritos()
        if (atual != null) {
            val ja = BrowserFavorites.has(lista, atual)
            coluna.addView(Estilo.botao(this, getString(if (ja) R.string.browser_fav_remove else R.string.browser_fav_save)).apply {
                setOnClickListener {
                    val i = coluna.indexOfChild(this)
                    guardarFavoritos(if (ja) BrowserFavorites.remove(lista, atual) else BrowserFavorites.add(lista, atual, web.title.orEmpty()))
                    montar(); focarLinha(coluna, i)
                }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        lista.forEach { f ->
            val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            linha.addView(Estilo.botao(this, f.title, false).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setOnClickListener { janela?.dismiss(); irPara(f.url) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            linha.addView(Estilo.botao(this, "✕", false).apply {
                contentDescription = getString(R.string.browser_fav_remove)
                setOnClickListener { val i = coluna.indexOfChild(linha); guardarFavoritos(BrowserFavorites.remove(favoritos(), f.url)); montar(); focarLinha(coluna, i) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = Estilo.dp(this@abrirFavoritos, Estilo.E2) })
            coluna.addView(linha, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@abrirFavoritos, Estilo.E1) })
        }
    }
    montar()
    val rolagem = android.widget.ScrollView(this).apply { addView(coluna) }
    val d = CaixaTv(this).setTitle(getString(R.string.browser_favs)).setView(rolagem)
        .setNegativeButton(android.R.string.cancel, null).create()
    janela = d
    d.show()
}
