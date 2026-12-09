package br.paulo.tvlauncher

import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.resources.R
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.Mural
import br.paulo.tvlauncher.home.IconeCard
import br.paulo.tvlauncher.settings.Extras

/*
 * Seção de notificações do painel rápido que saiu da PainelRapidoActivity (Refatoração G, frente G, 02/12/2026):
 * notificações de outros apps, avisos da própria TV, recados e lista de compras do mural, com o "Limpar tudo".
 * As views e o estado continuam na activity.
 */

internal fun PainelRapidoActivity.secaoAvisos(): View {
    txtSecao = Estilo.secao(this, getString(R.string.pr_notificacoes))
    linhaSecao = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(txtSecao, LinearLayout.LayoutParams(0, -2, 1f))
    }
    return linhaSecao
}

/** "Limpar tudo": pílula no pé do painel, só com notificação para limpar. */
internal fun PainelRapidoActivity.botaoLimpar(): View {
    limpar = Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.pr_limpar_tudo)).apply {
        isFocusable = true
        isClickable = true
        Estilo.comoBotao(this)
        typeface = Estilo.fonte(500)
        setPaddingRelative(dp(Estilo.E2 - 4), dp(7), dp(Estilo.E2 - 4), dp(7))
        background = Estilo.caixa(this@botaoLimpar)
        setOnClickListener {
            NotificacoesTv.atuais.forEach { OuvinteNotificacoes.dispensar(it.chave) }
            AvisoTv.limparHistorico(this@botaoLimpar)
        }
        setOnFocusChangeListener { v, foco ->
            // Foco do padrão único (26/11/2026): o jeito escolhido (Anel por padrão), não um branco próprio.
            v.background = if (foco) Estilo.fundoFocado(this@botaoLimpar, Estilo.RAIO, Estilo.caixa(this@botaoLimpar)) else Estilo.caixa(this@botaoLimpar)
            (v as TextView).setTextColor(when { !foco -> Estilo.TEXTO_2; Estilo.focoEscurece(this@botaoLimpar) -> Estilo.TEXTO_NO_FOCO; else -> Estilo.TEXTO })
        }
    }
    return limpar
}

internal fun PainelRapidoActivity.preencherAvisos() {
    val focoDentro = listaAvisos.hasFocus() || limpar.hasFocus()
    val avisos = NotificacoesTv.atuais
    val daTv = AvisoTv.historico(this)
    val mural = if (Extras.ligado(this, Extras.Chave.MURAL) && !ModoVisita.ativo(this)) Mural.ler(this) else Mural.Conteudo()
    // Mudança em notificação de outro app que não aparece aqui (ou repetida): não redesenha, o foco fica onde está.
    val assinatura = buildString {
        append(OuvinteNotificacoes.conectado)
        avisos.take(12).forEach { append('\u0001').append(it.chave).append('|').append(it.titulo).append('|').append(it.texto) }
        daTv.forEach { append('\u0002').append(it.quando).append('|').append(it.titulo).append('|').append(it.texto) }
        mural.recados.forEach { append('\u0003').append(it).append(mural.lido(it)) }
        mural.compras.forEach { append('\u0004').append(it) }
    }
    if (assinatura == assinaturaAvisos && listaAvisos.childCount > 0) return
    assinaturaAvisos = assinatura
    // Onde estava o foco: a linha (pela marca) e se era o X dela.
    val focado = listaAvisos.findFocus()
    var linhaFocada: View? = focado
    while (linhaFocada != null && linhaFocada.parent !== listaAvisos) linhaFocada = linhaFocada.parent as? View
    val chaveFocada = linhaFocada?.tag as? String
    val indiceFocado = linhaFocada?.let { listaAvisos.indexOfChild(it) } ?: -1
    val noX = focado?.tag == PainelRapidoActivity.TAG_X
    listaAvisos.removeAllViews()
    if (avisos.isEmpty()) { txtSecao.text = getString(R.string.pr_notificacoes); txtSecao.contentDescription = null }
    else contarNaSecao(txtSecao, getString(R.string.pr_notificacoes), avisos.size)
    limpar.visibility = if (avisos.isEmpty() && daTv.isEmpty()) View.GONE else View.VISIBLE
    if (avisos.isEmpty()) {
        listaAvisos.addView(Estilo.texto(this, Estilo.Papel.LEGENDA,
            getString(if (OuvinteNotificacoes.conectado) R.string.pr_sem_notificacoes else R.string.pr_notificacoes_desligadas)))
    }
    val agora = System.currentTimeMillis()
    for ((i, a) in avisos.take(12).withIndex()) {
        listaAvisos.addView(linhaAviso(a, agora), LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(Estilo.E1) })
    }
    // Central de avisos (ideia 35): os últimos avisos do próprio launcher (chuva, recado, manutenção...), que antes
    // sumiam quando o seguinte chegava. OK mostra de novo na tela; o X tira da lista.
    if (daTv.isNotEmpty()) {
        listaAvisos.addView(secaoContada(getString(R.string.pr_avisos_tv), daTv.size))
        val app = "Sofaly"   // nome do produto, não traduz
        for ((i, h) in daTv.withIndex()) {
            val a = NotificacoesTv.Aviso("tv:${h.quando}", packageName, app, h.titulo, h.texto, h.quando)
            listaAvisos.addView(linhaAviso(a, agora,
                aoAbrir = {
                    AvisoTv.mostrar(this, h.titulo, h.texto, 15, som = false, guardarSeApagada = false, historico = false); true
                },
                aoDispensar = { AvisoTv.dispensarDoHistorico(this, h.quando) }),
                LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(Estilo.E1) })
        }
    }
    // Mural na TV (ideia 39): a lista de compras do protetor, aqui com o controle: OK risca o item.
    val compras = mural.compras
    // Ideia 95: os recados fixos, editáveis pela TV: OK marca como lido (sai do protetor), X apaga.
    if (mural.recados.isNotEmpty()) {
        listaAvisos.addView(secaoContada(getString(R.string.pg_recado), mural.recados.size))
        for ((i, r) in mural.recados.withIndex())
            listaAvisos.addView(linhaRecado(r, mural.lido(r)), LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(Estilo.E1) })
    }
    if (compras.isNotEmpty()) {
        listaAvisos.addView(secaoContada(getString(R.string.pg_compras), compras.size))
        for ((i, item) in compras.withIndex())
            listaAvisos.addView(linhaCompra(item), LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(Estilo.E1) })
    }
    if (focoDentro) {
        val linhas = (0 until listaAvisos.childCount).map { listaAvisos.getChildAt(it) }
        val focaveis = linhas.map { focavelDaLinha(it) != null }
        val alvo = PainelRapidoActivity.linhaDoFoco(linhas.map { it.tag as? String }, focaveis, chaveFocada, indiceFocado)?.let { linhas[it] }
        val v = alvo?.let { l -> (if (noX) l.findViewWithTag<View>(PainelRapidoActivity.TAG_X) else null) ?: focavelDaLinha(l) }
        (v ?: blocosNaTela.lastOrNull() ?: tVisita.casca).requestFocus()
    }
}

/** Título de seção com contagem: "Recados · 2" na tela, "Recados, 2" no leitor de tela (QuickPanelSpeech). */
internal fun PainelRapidoActivity.secaoContada(nome: String, n: Int): TextView =
    Estilo.secao(this, nome).also { contarNaSecao(it, nome, n) }

internal fun contarNaSecao(t: TextView, nome: String, n: Int) {
    val (visto, falado) = QuickPanelSpeech.counted(nome, n)
    t.text = visto
    t.contentDescription = falado
}

/** O cartão focável de uma linha da lista (a própria linha, se ela é focável; senão o 1º filho). */
internal fun PainelRapidoActivity.focavelDaLinha(l: View): View? =
    if (l.isFocusable) l else (l as? ViewGroup)?.getChildAt(0)?.takeIf { it.isFocusable }

internal fun PainelRapidoActivity.linhaAviso(
    a: NotificacoesTv.Aviso, agora: Long,
    aoAbrir: () -> Boolean = { OuvinteNotificacoes.abrir(a.chave) },
    aoDispensar: () -> Unit = { OuvinteNotificacoes.dispensar(a.chave) },
): View {
    val quando = NotificacoesTv.haQuanto(a.quando, agora, getString(R.string.pr_ontem), getString(R.string.pr_agora))
    val icone = ImageView(this).apply {
        setImageDrawable(try { Images.systemIcon("QuickPanelNotices", packageManager, a.pacote) } catch (_: Exception) { null })
        clipToOutline = true
        outlineProvider = circulo()
    }
    val textos = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(Estilo.texto(this@linhaAviso, Estilo.Papel.LEGENDA, a.app + QuickPanelSpeech.DOT + quando).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        addView(Estilo.texto(this@linhaAviso, Estilo.Papel.CORPO, a.titulo).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        if (a.texto.isNotBlank()) addView(Estilo.texto(this@linhaAviso, Estilo.Papel.LEGENDA, a.texto).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
    }
    val cartao = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isFocusable = true
        isClickable = true
        Estilo.comoBotao(this)
        setPaddingRelative(dp(Estilo.E2 - 4), dp(Estilo.E1 + 4), dp(Estilo.E2 - 4), dp(Estilo.E1 + 4))
        background = Estilo.superficie(this@linhaAviso, false)
        // Um nome só para o leitor de tela: "YouTube, há 5 min, título, texto", sem o "·" e sem emoji nas pontas.
        contentDescription = QuickPanelSpeech.phrase(a.app, quando, a.titulo, a.texto)
        addView(icone, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(Estilo.E2 - 4) })
        addView(textos, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener { if (aoAbrir()) finish() }
        setOnFocusChangeListener { v, foco ->
            Estilo.focarLinha(v, foco)
            v.animate().scaleX(if (foco) Estilo.ESCALA_LINHA else 1f).scaleY(if (foco) Estilo.ESCALA_LINHA else 1f).setDuration(Estilo.FOCO_MS).start()
        }
    }
    val dispensar = botaoRedondo(IconeCard(this, "fechar"), getString(R.string.pr_dispensar)) { aoDispensar() }.apply { tag = PainelRapidoActivity.TAG_X }
    val linha = LinearLayout(this).apply {
        tag = "n:" + a.chave
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        addView(cartao, LinearLayout.LayoutParams(0, -2, 1f))
        addView(dispensar, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(Estilo.E1) })
    }
    // O X é mais baixo que o cartão: com o foco nele, a rolagem só garantia o X à vista e o cartão ficava cortado
    // embaixo (foto do dono, 11/11). Com o foco no cartão ou no X, a rolagem mostra a linha inteira, com folga
    // para o cartão crescer no foco.
    for (v in listOf(cartao, dispensar)) {
        val anterior = v.onFocusChangeListener
        v.setOnFocusChangeListener { alvo, foco ->
            anterior?.onFocusChange(alvo, foco)
            if (foco) linha.post { mostrarLinhaInteira(linha) }
        }
    }
    return linha
}

/** Ideia 95: um recado do mural. OK marca/desmarca como lido; o X apaga (o painel e o Claude veem na hora). */
internal fun PainelRapidoActivity.linhaRecado(recado: String, lido: Boolean): View {
    val texto = Estilo.texto(this, Estilo.Papel.CORPO, if (lido) "\u2713 " + recado else recado).apply {
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        alpha = if (lido) 0.6f else 1f
    }
    val cartao = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        isFocusable = true
        isClickable = true
        Estilo.comoBotao(this)
        setPaddingRelative(dp(Estilo.E2 - 4), dp(Estilo.E1 + 4), dp(Estilo.E2 - 4), dp(Estilo.E1 + 4))
        background = Estilo.superficie(this@linhaRecado, false)
        addView(texto)
        if (lido) addView(Estilo.texto(this@linhaRecado, Estilo.Papel.LEGENDA, getString(R.string.mu_ok_nao_lido)))   // "Lido" (sem a dica do OK)
        contentDescription = getString(if (lido) R.string.mu_lido_desc else R.string.mu_nao_lido_desc, recado)
        setOnFocusChangeListener { v, foco ->
            Estilo.focarLinha(v, foco)
            v.animate().scaleX(if (foco) Estilo.ESCALA_LINHA else 1f).scaleY(if (foco) Estilo.ESCALA_LINHA else 1f).setDuration(Estilo.FOCO_MS).start()
        }
        setOnClickListener {
            fundo.execute {
                Mural.editar(applicationContext) { Mural.marcarLido(it, recado, !lido) }
                ui.post { if (!isFinishing) preencherAvisos() }
            }
        }
    }
    val apagar = botaoRedondo(IconeCard(this, "fechar"), getString(R.string.mu_apagar, recado)) {
        fundo.execute {
            Mural.editar(applicationContext) { Mural.remover(it, Mural.Lista.RECADOS, recado) }
            ui.post { if (!isFinishing) preencherAvisos() }
        }
    }.apply { tag = PainelRapidoActivity.TAG_X }
    return LinearLayout(this).apply {
        tag = "r:$recado"
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        addView(cartao, LinearLayout.LayoutParams(0, -2, 1f))
        addView(apagar, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(Estilo.E1) })
    }
}

/** Um item da lista de compras. OK risca na hora e tira do mural meio segundo depois (dá para ver o que saiu). */
internal fun PainelRapidoActivity.linhaCompra(item: String): View = Estilo.texto(this, Estilo.Papel.CORPO, item).apply {
    tag = "c:$item"
    isFocusable = true
    isClickable = true
    Estilo.comoBotao(this)
    maxLines = 2
    ellipsize = TextUtils.TruncateAt.END
    contentDescription = getString(R.string.mural_riscar, item)
    setPaddingRelative(dp(Estilo.E2 - 4), dp(Estilo.E1 + 4), dp(Estilo.E2 - 4), dp(Estilo.E1 + 4))
    background = Estilo.superficie(this@linhaCompra, false)
    setOnFocusChangeListener { v, foco ->
        Estilo.focarLinha(v, foco)
        v.animate().scaleX(if (foco) Estilo.ESCALA_LINHA else 1f).scaleY(if (foco) Estilo.ESCALA_LINHA else 1f).setDuration(Estilo.FOCO_MS).start()
    }
    setOnClickListener {
        if (paintFlags and android.graphics.Paint.STRIKE_THRU_TEXT_FLAG != 0) return@setOnClickListener
        paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
        alpha = 0.6f
        fundo.execute {
            Mural.editar(applicationContext) { Mural.remover(it, Mural.Lista.COMPRAS, item) }
            ui.postDelayed({ if (!isFinishing) preencherAvisos() }, 500)
        }
    }
}

/** Rola o painel até a linha caber inteira, com uma folga embaixo (o foco cresce 2% e tem sombra). */
internal fun PainelRapidoActivity.mostrarLinhaInteira(linha: View) {
    val folga = dp(Estilo.E2)
    linha.requestRectangleOnScreen(android.graphics.Rect(0, -folga, linha.width, linha.height + folga), false)
}
