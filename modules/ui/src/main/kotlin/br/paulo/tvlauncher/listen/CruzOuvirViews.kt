package br.paulo.tvlauncher.listen

import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.home.CrossMeasures
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.CAPA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.CAT
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.NOME_LINHAS
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.PONTO
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.ROTULO_CAT
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.SUB_LINHAS
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.TEXTO_MAX

// Como a cruz de Ouvir ([CruzOuvir]) faz e preenche cada prateleira e cada item: texto que cabe, ícone e capa.
// Saiu de CruzOuvir.kt (fase 5 da refatoração G) sem mudar comportamento.

/**
 * Corta [texto] para caber em [linhas] na largura [largura] SEM reticências do layout: a parte (linha do texto) mais
 * comprida perde o fim primeiro, com "…" escrito no próprio texto. Era a regra da HOME (até 18/11/2026, quando a HOME passou a uma linha só), com
 * largura e linhas livres, porque aqui o nome também quebra em duas e o cartão tem outra largura.
 */
internal fun CruzOuvir.caber(texto: String, tv: TextView, largura: Int, linhas: Int): String {
    if (texto.isEmpty() || largura <= 0) return texto
    fun layout(s: String) = android.text.StaticLayout.Builder.obtain(s, 0, s.length, tv.paint, largura).setIncludePad(false).build()
    fun conta(s: String) = if (s.isEmpty()) 1 else layout(s).lineCount
    val partes = texto.split('\n').take(linhas).toMutableList()
    val n = partes.map(::conta).toMutableList()
    while (n.sum() > linhas) {
        val i = n.indices.filter { n[it] > 1 }.maxByOrNull { n[it] } ?: break
        val cabe = maxOf(1, linhas - (n.sum() - n[i]))
        val l = layout(partes[i])
        val inicio = l.getLineStart(cabe - 1)
        partes[i] = partes[i].substring(0, inicio) +
            TextUtils.ellipsize(partes[i].substring(inicio), tv.paint, largura.toFloat(), TextUtils.TruncateAt.END)
        n[i] = conta(partes[i])
    }
    return partes.joinToString("\n")
}

/** Nome de prateleira de lado: quebra entre palavras; uma palavra que não cabe na largura diminui a letra (até 15 sp). */
internal fun CruzOuvir.caberPalavra(tv: TextView, nome: String) {
    tv.text = nome
    var sp = CrossMeasures.FONTE_CATEGORIA
    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    fun maior() = nome.split(' ', '\n').maxOfOrNull { tv.paint.measureText(it) } ?: 0f
    // Também cabe nas linhas que o rótulo tem (caça 02/12/2026: "Mais ouvidas no mundo" quebrava em 3 linhas com
    // maxLines 2 e o "mundo" sumia sem reticências, no Rádio em pt e en). Mesma quebra do TextView.
    fun linhas() = android.text.StaticLayout.Builder.obtain(nome, 0, nome.length, tv.paint, dpi(ROTULO_CAT))
        .setIncludePad(false).setBreakStrategy(tv.breakStrategy).setHyphenationFrequency(tv.hyphenationFrequency)
        .build().lineCount
    while (sp > 15f && (maior() > dpi(ROTULO_CAT) || linhas() > tv.maxLines)) {
        sp -= 0.5f; tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    }
    // Letra grande (130%, 08/12/2026): "Sons para dormir" não cabia nem a 15 sp em 2 linhas e saía cortada. Ganha a 3ª linha
    // (a vertical do rótulo tem sobra); só então, se ainda não coube, corta com reticências, não some calado.
    // (a medida acima usa a largura cheia; o TextView real é um pouco mais estreito e quebrava em 3 linhas: #1658 não bastou, foto pt-letra130)
    tv.maxLines = maxOf(tv.maxLines, 3)
    tv.ellipsize = TextUtils.TruncateAt.END
}

// Ícone e nome lado a lado, sem se cobrir: a transparência vai em cada desenho, sem camada fora da tela (saveLayer)
// a cada quadro. Mesma correção da HomeCruz (#319); medido na Sala 21/11/2026: aqui o quadro levava p50 32 ms.
internal fun CruzOuvir.criarCategoria(p: CruzOuvir.Prateleira): View = object : LinearLayout(context) {
    override fun hasOverlappingRendering() = false
}.apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER_HORIZONTAL
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    addView(ImageView(context).apply { setImageDrawable(IconeOuvir(p.icone)) }, LinearLayout.LayoutParams(dpi(CAT), dpi(CAT)))
    addView(TextView(context).apply {
        text = p.nome
        setTextSize(TypedValue.COMPLEX_UNIT_SP, CrossMeasures.FONTE_CATEGORIA)
        setTextColor(CrossMeasures.COR_CATEGORIA)
        typeface = fonteForte
        maxLines = 2
        includeFontPadding = false
        gravity = Gravity.CENTER_HORIZONTAL
        maxWidth = dpi(ROTULO_CAT)
        setShadowLayer(dp(6f), 0f, 0f, 0x99000000.toInt())
        caberPalavra(this, p.nome)
    }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(6) })
    pivotX = dp(75f); pivotY = dp(CAT / 2f)
    alpha = 0f; visibility = View.INVISIBLE
}

internal fun CruzOuvir.criarItem(): CruzOuvir.ItemView {
    val capa = CapaOuvir(context).apply { fonte(fonteForte) }
    val nome = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, CrossMeasures.FONTE_ESCOLHIDO)
        setTextColor(Estilo.TEXTO)
        typeface = fonteForte
        // Até 2 linhas (título de episódio é longo; na HOME o nome cabe em uma). A 2ª empurra os vizinhos de baixo.
        maxLines = NOME_LINHAS
        includeFontPadding = false
        maxWidth = dpi(TEXTO_MAX)
        setLineSpacing(dp(2f), 1f)
        setShadowLayer(dp(8f), 0f, 0f, 0x99000000.toInt())
    }
    val ponto = View(context).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Estilo.ACENTO) } }
    val sub = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, CrossMeasures.FONTE_SUB)
        setTextColor(CrossMeasures.COR_SUB)
        typeface = fonte
        maxLines = SUB_LINHAS
        includeFontPadding = false
        setLineSpacing(dp(3f), 1f)
        setShadowLayer(dp(6f), 0f, 0f, 0x99000000.toInt())
    }
    val linhaNome = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
        // o ponto fica na altura da 1ª linha do nome (com duas linhas, não desce para o meio)
        addView(ponto, LinearLayout.LayoutParams(dpi(PONTO), dpi(PONTO)).apply { marginEnd = dpi(10); topMargin = dpi(14) })
        addView(nome, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }
    val textos = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.TOP
        setPaddingRelative(0, dpi(CrossMeasures.TEXTO_TOPO), 0, 0)
        addView(linhaNome, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(sub, LinearLayout.LayoutParams(dpi(TEXTO_MAX), LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(8); marginStart = dpi(PONTO + 10) })
    }
    // Os vizinhos ficam meio transparentes (ALFA_COLUNA): com o padrão (hasOverlappingRendering = true) cada um vira
    // uma camada fora da tela (saveLayer do tamanho do item) em TODO quadro, mesmo parado. Capa e textos não se
    // cobrem, então aplicar a transparência em cada desenho dá o mesmo resultado (igual à HomeCruz, #319).
    val raiz = object : LinearLayout(context) {
        override fun hasOverlappingRendering() = false
    }.apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
        clipChildren = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(capa, LinearLayout.LayoutParams(dpi(CAPA), dpi(CAPA)))
        addView(textos, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { marginStart = dpi(20) })
        if (barra) textos.visibility = View.GONE   // na Barra o texto do item fica no bloco acima da fileira
        pivotX = 0f; pivotY = dp(CAPA / 2f)
        visibility = View.INVISIBLE
        alpha = 0f
    }
    return this.ItemView(raiz, capa, nome, sub, ponto).also { iv ->
        // O texto mudou de tamanho (outra rádio, outra língua): a coluna se rearruma com as linhas novas.
        sub.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val n = sub.lineCount.coerceIn(1, SUB_LINHAS)
            if (n != iv.linhas) { iv.linhas = n; post { posicionar(animar = true) } }
        }
        nome.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val n = nome.lineCount.coerceIn(1, NOME_LINHAS)
            if (n != iv.linhasNome) { iv.linhasNome = n; post { posicionar(animar = true) } }
        }
    }
}

internal fun CruzOuvir.preencher(v: CruzOuvir.ItemView, item: CruzOuvir.Item) {
    v.item = item
    val nome = caber(item.nome, v.nome, dpi(TEXTO_MAX - PONTO - 10), NOME_LINHAS)
    if (v.nome.text.toString() != nome) v.nome.text = nome
    val sub = caber(item.sub, v.sub, dpi(TEXTO_MAX), SUB_LINHAS)
    if (v.sub.text.toString() != sub) v.sub.text = sub
    v.sub.visibility = if (item.sub.isEmpty()) View.GONE else View.VISIBLE
    val tipo = item.icone
    if (tipo == null) { if (v.capa.icone != null) v.capa.icone = null }
    else if ((v.capa.icone as? IconeOuvir)?.tipo != tipo) v.capa.icone = IconeOuvir(tipo)
    v.capa.cor = item.cor
    v.capa.monograma = item.monograma
    v.capa.cobrir = item.cobrir
    v.capa.progresso = item.progresso
    item.imagem?.let { v.capa.mostrar(it) }
    v.capa.invalidateOutline()
}

