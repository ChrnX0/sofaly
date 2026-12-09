package br.paulo.tvlauncher.listen

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.home.CrossMeasures
import br.paulo.tvlauncher.home.MolaViews
import br.paulo.tvlauncher.home.SonsCruz
import br.paulo.tvlauncher.player.PlayerLogos

/**
 * A cruz das telas Rádio e Podcasts (redesenho do Ouvir, 18/11/2026; dono: "a tela de podcast e de rádio está BEM ruim").
 * O mesmo jeito de andar da tela inicial em cruz ([HomeCruz]), para quem já sabe usar a HOME não ter nada a aprender:
 *  - uma LINHA de prateleiras (Tocando, Favoritas, Recentes, Perto...) que ◀ ▶ trocam;
 *  - na prateleira em foco, uma COLUNA de itens que ▲ ▼ percorrem; o escolhido fica grande, com o ponto laranja à esquerda
 *    do nome e a informação útil em até 4 linhas embaixo; os vizinhos encolhem e somem aos poucos;
 *  - OK abre/toca no SOLTAR; OK segurado abre as opções do item (quando há) e a dica no canto diz isso;
 *  - movimento em mola ([MolaViews]), com a "onda" dos vizinhos; ícones Linha, cada um na sua cor ([IconeOuvir]).
 * Diferente da HOME: cada item tem CAPA (logo da rádio, capa do podcast, ou as iniciais sobre a cor dele), e o canto de
 * cima à direita mostra o que está TOCANDO AGORA (capa grande, nome, informação e progresso), com a arte desfocada no
 * fundo da tela. Medidas e fontes são as da HomeCruz, repetidas no CrossMeasures (no :ui), para as duas telas baterem.
 *
 * Desempenho: as views de uma prateleira só são criadas quando ela ganha o foco pela 1ª vez; quem não aparece fica GONE
 * (não mede nem desenha); cada tecla só anima translação, alfa e escala. A posição da música ([tempo]) muda só o texto
 * de largura fixa e a barra do cartão, sem refazer o layout da tela.
 */
class CruzOuvir(ctx: Context, internal val fonte: Typeface, internal val fonteForte: Typeface) : FrameLayout(ctx), br.paulo.tvlauncher.input.FocusMemory.RemembersPlace {

    /** Um item da coluna. [abrir] roda no OK; [opcoes] no OK segurado (null = segurar é igual a apertar). */
    class Item(
        val id: String, val nome: String, val sub: String,
        val icone: IconeOuvir.Tipo? = null,
        val capa: String = "", val cor: Int = Estilo.GRAFITE_QUADRO, val monograma: String = "",
        val cobrir: Boolean = false, val progresso: Float? = null,
        val abrir: () -> Unit = NADA, val opcoes: (() -> Unit)? = null,
        /** Imagem já pronta (ícone de um app, na tela Jogos): fica no lugar da [capa] baixada. */
        val imagem: android.graphics.drawable.Drawable? = null,
    )
    class Prateleira(val id: String, val nome: String, val icone: IconeOuvir.Tipo, val itens: List<Item>)
    /** O cartão "Tocando agora". [progresso] null = rádio (ao vivo, sem barra); [tempo] = "12:30 de 58:00". */
    class Tocando(
        val titulo: String, val linhas: String, val capa: String, val cor: Int, val monograma: String, val cobrir: Boolean,
        val progresso: Float?, val tempo: String?, val pausado: Boolean, val aoVivo: String? = null,
        /** Id do que toca (a rádio): com o foco nele, o item já diz "Tocando agora" e o cartão sai (não repete). */
        val chave: String? = null,
    )

    companion object {
        /** O [Item.abrir] de quem só informa ("nenhuma recente ainda"). */
        val NADA: () -> Unit = {}
        // Geometria da HomeCruz (dp numa tela de 960 x 540): o mesmo lugar da linha, da coluna e das prateleiras.
        internal val LINHA get() = CrossMeasures.LINHA
        internal val COLUNA get() = CrossMeasures.COLUNA
        internal val CAPA get() = CrossMeasures.ICONE_A          // capa quadrada de 94 dp no item escolhido
        internal val CAT get() = CrossMeasures.CAT_A             // ícone da prateleira na linha (70 dp)
        internal val ESCALA_PEQUENO get() = CrossMeasures.ESCALA_PEQUENO
        internal val PASSO_COLUNA get() = CrossMeasures.PASSO_COLUNA
        internal val VAO_ESCOLHIDO get() = CrossMeasures.VAO_ESCOLHIDO
        internal val VAO_CIMA get() = CrossMeasures.VAO_CIMA
        internal val CAT_ESQUERDA get() = CrossMeasures.CAT_ESQUERDA
        internal val CAT_DIREITA get() = CrossMeasures.CAT_DIREITA
        internal val PASSO_CATS get() = CrossMeasures.PASSO_CATS
        internal val ROTULO_Y get() = CrossMeasures.ROTULO_Y
        internal const val ROTULO_VAO = 40f   // do topo do item escolhido ao topo do nome da prateleira, quando nada há acima
        internal val TEXTO_MAX get() = CrossMeasures.TEXTO_MAX
        internal val SUB_LINHAS get() = CrossMeasures.SUB_LINHAS
        internal val SUB_SOBRA get() = CrossMeasures.SUB_SOBRA
        internal val TELA_L get() = CrossMeasures.TELA_L
        internal val PONTO get() = CrossMeasures.PONTO
        internal val LARGURA_ITEM get() = CrossMeasures.LARGURA_ITEM
        /** O nome do escolhido em até 2 linhas, e a sobra embaixo para a 2ª (dp). */
        const val NOME_LINHAS = 2
        /** Largura do nome de uma prateleira de lado: o vão entre dois ícones vizinhos, menos uma folga. */
        val ROTULO_CAT get() = (PASSO_CATS - 8).toInt()
        const val NOME_SOBRA = 44
        internal val ALFA_COLUNA get() = CrossMeasures.ALFA_COLUNA

        // Cartão "Tocando agora" (canto de cima à direita, acima da linha das prateleiras: termina antes de y = 200).
        const val CARTAO_X = 556f      // 02/12: a pílula da hora da ilha (centro, até ~546 dp) cobria o rótulo do cartão em Jogos; o cartão sai dela e perde largura de texto, a borda direita é a mesma
        const val CARTAO_Y = 30f
        const val CARTAO_CAPA = 120
        const val CARTAO_TEXTO = 240     // largura do texto à esquerda da capa
        const val FONTE_CARTAO_TITULO = 21f
        const val FONTE_CARTAO = 18f
        const val FONTE_TITULO = 32f     // nome da tela ("Rádio"); era 26 e perdia para o rótulo laranja (crítica 19/11/2026)
        const val ONDA_MS = CrossMeasures.ONDA_MS
        const val ONDA_MAX_MS = CrossMeasures.ONDA_MAX_MS
        const val APERTO = CrossMeasures.APERTO
        const val APERTO_MS = CrossMeasures.APERTO_MS
        /** Arte do fundo: baixada bem pequena (32 px) e esticada; o próprio esticar já desfoca, sem custo de GPU. */
        const val ARTE_LADO = 32
        const val ARTE_ALFA = 0.24f
        /** Largura (dp) do véu que escurece a coluna à esquerda. */
        const val VEU_ESQUERDA = 600

        // Jeito Barra (dp numa tela de 960 x 540): a fileira embaixo, acima das dicas, como a barra da HOME.
        private const val TELA_A = 540f
        internal val BARRA_X get() = Estilo.MARGEM_LATERAL.toFloat()
        internal val BARRA_Y get() = TELA_A - 68f - CAPA / 2f   // centro da fileira: a base dela 68 dp acima do fim da tela
        internal const val BARRA_VAO = 22f
        internal const val BARRA_ESCALA = 0.78f
        internal const val BARRA_ALFA = 0.8f
        internal const val BARRA_SALTO = 70f       // quanto a prateleira vizinha fica acima/abaixo, para entrar deslizando
        private const val BARRA_TEXTO_L = 620     // largura do bloco de texto (não chega ao cartão "Tocando agora")
        private const val BARRA_TEXTO_VAO = 18f   // do bloco de texto ao topo da fileira
    }

    /**
     * Jeito Barra (coerência das telas, 24/11/2026; ScreenStyle.STRIP): a mesma leitura da HOME de barra única. Os itens
     * da prateleira viram uma FILEIRA embaixo (◀ ▶ andam), ▲ ▼ trocam a prateleira, e o nome do grupo, do item e a
     * informação dele ficam na linha acima da fileira. Decidido ao criar a tela.
     */
    internal val barra = br.paulo.tvlauncher.home.ScreenStyle.barra(ctx)
    internal var barraBloco: LinearLayout? = null
    internal var barraGrupo: TextView? = null
    internal var barraNome: TextView? = null
    internal var barraSub: TextView? = null


    var aoMudar: ((Prateleira, Item) -> Unit)? = null
    /** Som de cada passo ([SonsCruz]); quem usa decide se toca (a tela não pia por cima da música). */
    var aoSom: ((SonsCruz.Som) -> Unit)? = null

    internal var prats: List<Prateleira> = emptyList()
    internal var cat = 0
    private val sel = HashMap<String, String>()        // prateleira -> item escolhido (pelo id: a lista muda)
    internal val viewsCat = ArrayList<View>()
    internal val viewsItem = HashMap<String, List<ItemView>>()   // criadas sob demanda
    private var assinatura: List<String>? = null
    internal val mola = MolaViews(this)
    internal val dm = resources.displayMetrics
    internal fun dp(v: Float) = v * dm.density
    internal fun dpi(v: Int) = (v * dm.density + 0.5f).toInt()
    internal var amortece = MolaViews.AMORTECE

    private val arte: ImageView
    private val veu: ColumnVeil
    /** Para onde a arte do fundo está indo (0 = sem arte): o véu só entra no fundo sem arte. */
    private var arteAlvo = 0f
    private val pintarVeu: (android.graphics.Canvas, Float, Float) -> Unit = { c, w, h -> ColumnVeil.pintar(c, w, h, dpi(VEU_ESQUERDA)) }
    private val titulo: TextView
    internal val rotulo: TextView
    internal val cabecalho: LinearLayout
    private var tocandoAgora: Tocando? = null
    internal val posicao: TextView
    internal val cartao: LinearLayout
    private val cartaoCapa: CapaOuvir
    private val cartaoRotulo: TextView
    private val cartaoTitulo: TextView
    private val cartaoLinhas: TextView
    private val cartaoBarra: Barra
    private val cartaoTempo: TextView
    private val dicas: LinearLayout

    internal inner class ItemView(val raiz: LinearLayout, val capa: CapaOuvir, val nome: TextView, val sub: TextView, val ponto: View) {
        var linhas = 1
        var linhasNome = 1
        var item: Item? = null
    }

    /** Barra de progresso do cartão (só desenha; mudar o valor não refaz o layout). */
    private inner class Barra(c: Context) : View(c) {
        var valor = 0f
            set(v) { if (field != v) { field = v.coerceIn(0f, 1f); invalidate() } }
        private val trilho = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x59FFFFFF }
        private val cheio = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Estilo.ACENTO }
        private val r = android.graphics.RectF()
        override fun onDraw(c: android.graphics.Canvas) {
            val a = height.toFloat(); r.set(0f, 0f, width.toFloat(), a)
            c.drawRoundRect(r, a / 2, a / 2, trilho)
            if (valor > 0f) { r.right = maxOf(a, width * valor); c.drawRoundRect(r, a / 2, a / 2, cheio) }
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = false
        // Como a cruz da HOME (HomeCruz): posição absoluta por translationX a partir da esquerda. Em árabe os filhos
        // começavam na borda direita e Rádio, Podcasts e Jogos saíam da tela (telas ar, 01/12/2026). Fica sempre da
        // esquerda para a direita; o texto em árabe continua escrito na direção dele.
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        clipChildren = false
        clipToPadding = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES

        // Arte do que está tocando, desfocada, atrás de tudo (some sem nada tocando).
        arte = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(arte, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // Véus: escurece a arte em cima e embaixo, e mais à esquerda (o texto da coluna fica sempre legível). Os dois num
        // desenho só (ColumnVeil): eram duas camadas a mais por quadro na placa de vídeo (30/11/2026).
        veu = ColumnVeil(ctx, dpi(VEU_ESQUERDA))
        addView(veu, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        titulo = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, FONTE_TITULO); setTextColor(Estilo.TEXTO); typeface = fonteForte
            includeFontPadding = false; maxLines = 1
            setShadowLayer(dp(8f), 0f, 0f, 0x99000000.toInt())
        }
        addView(titulo, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        titulo.translationX = dp(COLUNA - CAPA / 2f); titulo.translationY = dp(34f)

        rotulo = TextView(ctx).apply {
            // Régua de estilo (22/11/2026), igual à cruz da HOME: nome do grupo em creme 72%, leve, sem maiúsculas.
            setTextSize(TypedValue.COMPLEX_UNIT_SP, CrossMeasures.FONTE_ROTULO); setTextColor(Estilo.TEXTO_2); typeface = fonteForte
            includeFontPadding = false; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            // No lugar fixo de cima o nome fica na altura do cartão da direita: não passa do começo dele.
            maxWidth = dpi((CARTAO_X - 16f - (COLUNA - CAPA / 2f)).toInt())
            setShadowLayer(dp(6f), 0f, 0f, 0x99000000.toInt())
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        posicao = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, CrossMeasures.FONTE_POSICAO); setTextColor(CrossMeasures.COR_SUB); typeface = fonte
            includeFontPadding = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setShadowLayer(dp(6f), 0f, 0f, 0x99000000.toInt())
            visibility = View.GONE   // régua 22/11/2026: o "5 de 6" sai da tela (o TalkBack continua lendo)
        }
        cabecalho = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
            addView(rotulo, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(posicao, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dpi(14) })
        }
        addView(cabecalho, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        cabecalho.translationX = dp(COLUNA - CAPA / 2f); cabecalho.translationY = dp(ROTULO_Y)

        // ---- cartão "Tocando agora": texto à esquerda, capa grande à direita
        cartaoRotulo = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f); setTextColor(Estilo.ACENTO); typeface = fonteForte   // régua: mín. 18 sp
            includeFontPadding = false; maxLines = 1
        }
        cartaoTitulo = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, FONTE_CARTAO_TITULO); setTextColor(Estilo.TEXTO); typeface = fonteForte
            maxLines = 2; includeFontPadding = false; setLineSpacing(dp(2f), 1f)
            setShadowLayer(dp(6f), 0f, 0f, 0x99000000.toInt())
        }
        cartaoLinhas = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, FONTE_CARTAO); setTextColor(CrossMeasures.COR_SUB); typeface = fonte
            maxLines = 2; includeFontPadding = false; setLineSpacing(dp(2f), 1f)
            setShadowLayer(dp(6f), 0f, 0f, 0x99000000.toInt())
        }
        cartaoBarra = Barra(ctx)
        cartaoTempo = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, FONTE_CARTAO); setTextColor(CrossMeasures.COR_SUB); typeface = fonte
            maxLines = 1; includeFontPadding = false
        }
        val textoCartao = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(cartaoRotulo, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(cartaoTitulo, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(8) })
            addView(cartaoLinhas, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(6) })
            addView(cartaoBarra, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dpi(5)).apply { topMargin = dpi(10) })
            // Largura e altura fixas: o texto do tempo muda a cada segundo sem pedir layout novo da tela.
            addView(cartaoTempo, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dpi(22)).apply { topMargin = dpi(6) })
        }
        cartaoCapa = CapaOuvir(ctx, 16f).apply { fonte(fonteForte); elevation = dp(8f) }
        cartao = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP; alpha = 0f; visibility = View.INVISIBLE
            clipChildren = false; clipToPadding = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(textoCartao, LinearLayout.LayoutParams(dpi(CARTAO_TEXTO), LayoutParams.WRAP_CONTENT))
            addView(cartaoCapa, LinearLayout.LayoutParams(dpi(CARTAO_CAPA), dpi(CARTAO_CAPA)).apply { marginStart = dpi(16) })
        }
        addView(cartao, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        cartao.translationX = dp(CARTAO_X); cartao.translationY = dp(CARTAO_Y)

        dicas = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        // Fica à direita: a coluna da cruz desce pelo canto de baixo à esquerda e as dicas passariam por cima dela
        // (tentado na crítica de 19/11/2026; o teste de telas acusou a sobreposição). Margem = a das outras telas.
        addView(dicas, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = dpi(Estilo.MARGEM_LATERAL); bottomMargin = dpi(20)
        })

        if (barra) montarBarra(ctx)
        setOnFocusChangeListener { _, _ -> posicionar(animar = false); anunciar() }
    }

    /** O bloco de texto do jeito Barra: grupo (creme apagado), nome do item e a informação, presos acima da fileira. */
    private fun montarBarra(ctx: Context) {
        val grupo = Estilo.texto(ctx, Estilo.Papel.LEGENDA).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val nome = Estilo.texto(ctx, Estilo.Papel.TITULO).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; typeface = fonteForte }
        val sub = Estilo.texto(ctx, Estilo.Papel.LEGENDA).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        for (t in listOf(grupo, nome, sub)) t.setShadowLayer(dp(6f), 0f, 0f, 0x99000000.toInt())
        val bloco = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(grupo, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(nome, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(6) })
            addView(sub, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(6) })
        }
        addView(bloco, indexOfChild(cartao), LayoutParams(dpi(BARRA_TEXTO_L), LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
            marginStart = dpi(Estilo.MARGEM_LATERAL)
            bottomMargin = dpi((TELA_A - (BARRA_Y - CAPA / 2f) + BARRA_TEXTO_VAO).toInt())
        })
        barraBloco = bloco; barraGrupo = grupo; barraNome = nome; barraSub = sub
        cabecalho.visibility = View.GONE
        // O título da tela no lugar do título das outras telas (margem do sistema), não na coluna da cruz.
        titulo.translationX = dp(Estilo.MARGEM_LATERAL.toFloat()); titulo.translationY = dp(Estilo.MARGEM_VERTICAL + 9f)
    }

    fun definirTitulo(t: String) { titulo.text = t; contentDescription = t }

    /** A barra de dicas do canto (tecla -> o que faz). Sempre visível: o OK segurado não fica escondido. */
    fun definirDicas(vararg pares: Pair<String, String>) {
        dicas.removeAllViews()
        dicas.addView(Estilo.barraDicas(context, *pares))   // a mesma barra de todo o sistema (crítica de design 19/11/2026)
    }

    // ------------------------------------------------------------------ conteúdo

    /**
     * Troca as prateleiras. Mesmos ids: atualiza textos e capas no lugar (música nova, episódio novo), sem mexer no foco.
     * Ids diferentes: refaz as views e fica no mesmo item (ou no vizinho, se ele sumiu). [focar]: (prateleira, item?)
     * para onde levar o foco agora (resultado de uma busca, o tocando que começou).
     */
    fun definir(novas: List<Prateleira>, pedido: Pair<String, String?>? = null) {
        val focar = lugarSalvo(novas, pedido)
        val sig = novas.flatMap { p -> listOf("#" + p.id) + p.itens.map { it.id } }
        val antesPrat = prats.getOrNull(cat)?.id
        val antesItem = itemAtual()
        if (sig == assinatura && focar == null) {
            prats = novas
            for (p in novas) viewsItem[p.id]?.let { vs -> p.itens.forEachIndexed { i, it -> vs.getOrNull(i)?.let { v -> preencher(v, it) } } }
            for ((j, p) in novas.withIndex()) (viewsCat.getOrNull(j) as? ViewGroup)?.let { caberPalavra(it.getChildAt(1) as TextView, p.nome) }
            val agora = itemAtual()
            if (agora != null && (antesItem?.nome != agora.nome || antesItem.sub != agora.sub)) avisarMudanca()
            posicionar(animar = false)
            return
        }
        // A prateleira que sumiu deixa o foco na vizinha (pela posição); o item, pelo id ou pela mesma posição.
        val antesIdx = cat
        val antigas = prats
        prats = novas
        assinatura = sig
        for (v in viewsCat) { mola.esquecer(v); removeView(v) }
        viewsCat.clear()
        for (vs in viewsItem.values) for (v in vs) { mola.esquecer(v.raiz); removeView(v.raiz) }
        viewsItem.clear()
        for (p in novas) {
            viewsCat += criarCategoria(p).also { addView(it, indexOfChild(cartao), LayoutParams(dpi(150), LayoutParams.WRAP_CONTENT)) }
        }
        // posição de cada prateleira: a lembrada (id), ou a mesma posição na lista nova
        for (p in novas) {
            val lembrado = sel[p.id]
            if (lembrado == null || p.itens.none { it.id == lembrado }) {
                val antiga = antigas.firstOrNull { it.id == p.id }
                val i = antiga?.itens?.indexOfFirst { it.id == lembrado }?.takeIf { it >= 0 } ?: 0
                p.itens.getOrNull(i.coerceAtMost(p.itens.size - 1))?.let { sel[p.id] = it.id }
            }
        }
        cat = when {
            focar != null -> novas.indexOfFirst { it.id == focar.first }.takeIf { it >= 0 }
            antesPrat != null -> novas.indexOfFirst { it.id == antesPrat }.takeIf { it >= 0 }
            else -> null
        } ?: antesIdx.coerceIn(0, (novas.size - 1).coerceAtLeast(0))
        focar?.second?.let { id -> novas.getOrNull(cat)?.takeIf { p -> p.itens.any { it.id == id } }?.let { sel[it.id] = id } }
        posicionar(animar = false)
        avisarMudanca()
    }

    /** Leva o foco para (prateleira, item) sem refazer nada; false se não existe. */
    fun ir(prateleira: String, item: String? = null, animar: Boolean = true): Boolean {
        val j = prats.indexOfFirst { it.id == prateleira }.takeIf { it >= 0 } ?: return false
        if (item != null && prats[j].itens.any { it.id == item }) sel[prateleira] = item
        amortece = MolaViews.AMORTECE_SALTO
        cat = j
        posicionar(animar); avisarMudanca()
        return true
    }

    // Recriada ou de volta do processo morto, a cruz volta à mesma prateleira e item (FocusMemory.kt, 09/12/2026).
    // A tela monta a cruz de novo quando os dados chegam (e pede o foco "de abertura"): até a primeira tecla, ou 15 s,
    // o lugar salvo vence esse pedido; antes disso o rádio voltava sempre para a 1ª prateleira.
    private var salvo: Pair<String, String?>? = null
    private var salvoAte = 0L

    private fun lugarSalvo(novas: List<Prateleira>, pedido: Pair<String, String?>?): Pair<String, String?>? {
        val s = salvo ?: return pedido
        if (android.os.SystemClock.uptimeMillis() > salvoAte) { salvo = null; return pedido }
        val p = novas.firstOrNull { it.id == s.first } ?: return pedido
        val i = s.second?.takeIf { id -> p.itens.any { it.id == id } }
        val jaLa = prats.getOrNull(cat)?.id == s.first && (i == null || itemAtual()?.id == i)
        return if (pedido == null && jaLa) null else s.first to i
    }

    override fun place(): String? = prats.getOrNull(cat)?.let { p -> p.id + "\u0000" + (itemAtual()?.id ?: "") }
    override fun goTo(place: String): Boolean {
        val p = place.substringBefore('\u0000'); val i = place.substringAfter('\u0000').ifEmpty { null }
        salvo = p to i; salvoAte = android.os.SystemClock.uptimeMillis() + 15_000
        val prat = prats.firstOrNull { it.id == p } ?: return false
        if (i != null && prat.itens.none { it.id == i }) return false
        return ir(p, i, animar = false)
    }

    fun itemAtual(): Item? = prats.getOrNull(cat)?.let { p -> p.itens.firstOrNull { it.id == sel[p.id] } ?: p.itens.firstOrNull() }
    fun prateleiraAtual(): Prateleira? = prats.getOrNull(cat)
    internal fun indiceSel(p: Prateleira): Int = p.itens.indexOfFirst { it.id == sel[p.id] }.coerceAtLeast(0)

    /** O cartão "Tocando agora" (null = some, e a arte do fundo também). */
    fun tocando(t: Tocando?) {
        val animar = isAttachedToWindow && !MolaViews.semAnimacao(this)
        tocandoAgora = t
        if (t == null) {
            mola.mover(cartao, dp(CARTAO_X + 24f), dp(CARTAO_Y), 0f, 1f, animar)
            arteAlvo = 0f
            arte.animate().alpha(0f).setDuration(if (animar) 400 else 0).withEndAction { veuNoFundo(true) }.start()
            return
        }
        cartaoRotulo.text = t.aoVivo ?: context.getString(if (t.pausado) R.string.ouv_pausado else R.string.ouv_tocando_agora)   // régua: sem maiúsculas
        cartaoRotulo.setTextColor(if (t.pausado) CrossMeasures.COR_SUB else Estilo.ACENTO)
        val titulo = caber(t.titulo, cartaoTitulo, dpi(CARTAO_TEXTO), 2)
        if (cartaoTitulo.text.toString() != titulo) cartaoTitulo.text = titulo
        val linhas = caber(t.linhas, cartaoLinhas, dpi(CARTAO_TEXTO), 2)
        if (cartaoLinhas.text.toString() != linhas) cartaoLinhas.text = linhas
        cartaoLinhas.visibility = if (t.linhas.isEmpty()) View.GONE else View.VISIBLE
        cartaoCapa.cor = t.cor; cartaoCapa.monograma = t.monograma; cartaoCapa.cobrir = t.cobrir
        cartaoCapa.carregar(t.capa, 300)
        // Cartão só de texto (o "Esta semana" da tela Jogos): sem capa, o quadro vazio some.
        cartaoCapa.visibility = if (t.capa.isEmpty() && t.monograma.isEmpty()) View.GONE else View.VISIBLE
        tempo(t.progresso, t.tempo)
        mostrarCartao(animar)
        if (arte.tag != t.capa) {
            if (t.capa.isEmpty()) { arte.setImageDrawable(null); arte.tag = "" } else PlayerLogos.carregar(context, t.capa, arte, ARTE_LADO)
        }
        val semArte = t.capa.isEmpty()
        arteAlvo = if (semArte) 0f else ARTE_ALFA
        if (!semArte) veuNoFundo(false)   // a arte entra entre o fundo e o véu: o véu volta a ser camada própria
        arte.animate().alpha(arteAlvo).setDuration(if (animar) 600 else 0)
            .withEndAction { if (semArte) veuNoFundo(true) }.start()
    }

    /**
     * O véu da coluna vai DENTRO do fundo de vidro enquanto não há arte entre os dois (30/11/2026, #714): na Sala, fundo
     * + véu em camadas próprias levavam a Rádio a 61 ms por quadro; sem os dois, 11 ms. Só quando o fundo é o vidro da
     * própria tela e cobre exatamente esta view (senão o véu fica como View, como antes).
     */
    private fun veuNoFundo(junto: Boolean) {
        val pai = parent as? View
        val vidro = pai?.background as? br.paulo.tvlauncher.home.GlassDrawable
        val cabe = pai != null && left == 0 && top == 0 && width == pai.width && height == pai.height
        val fundir = junto && arteAlvo == 0f && arte.alpha == 0f && vidro != null && cabe
        vidro?.sobre = if (fundir) pintarVeu else null
        veu.visibility = if (fundir) View.GONE else View.VISIBLE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { veuNoFundo(arteAlvo == 0f) }
    }

    /** Com o foco no item que está tocando, o cartão sai: a linha do item já diz o mesmo (pente fino 19/11/2026). */
    private fun repete(): Boolean {
        val c = tocandoAgora?.chave ?: return false
        val id = itemAtual()?.id ?: return false
        return id == c || id.endsWith(":$c")
    }

    internal fun mostrarCartao(animar: Boolean) {
        if (tocandoAgora == null) return
        val some = repete()
        val alvo = if (some) 0f else 1f
        if (cartao.alpha != alvo || (!some && cartao.visibility != View.VISIBLE))
            mola.mover(cartao, dp(if (some) CARTAO_X + 24f else CARTAO_X), dp(CARTAO_Y), alvo, 1f, animar)
    }

    /** A cada segundo: só a barra e o texto do tempo (sem layout). */
    fun tempo(progresso: Float?, texto: String?) {
        cartaoBarra.visibility = if (progresso == null) View.GONE else View.VISIBLE
        if (progresso != null) cartaoBarra.valor = progresso
        val t = caber(texto.orEmpty(), cartaoTempo, dpi(CARTAO_TEXTO), 1)
        if (cartaoTempo.text.toString() != t) cartaoTempo.text = t
        cartaoTempo.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE
    }

    // ------------------------------------------------------------------ teclas

    private var repeticao = 0

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        salvo = null   // a pessoa mexeu: o lugar salvo não manda mais
        repeticao = event.repeatCount
        // Na Barra os eixos trocam: a fileira anda de lado e as prateleiras ficam uma acima da outra (como os mundos da HOME).
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (barra) andarItem(-1) else andarPrateleira(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (barra) andarItem(1) else andarPrateleira(1)
            KeyEvent.KEYCODE_DPAD_UP -> if (barra) andarPrateleira(-1) else andarItem(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (barra) andarPrateleira(1) else andarItem(1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> event.startTracking()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER && keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) return false
        val op = itemAtual()?.opcoes ?: return false   // sem opções: o soltar abre normalmente
        op()
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val ok = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (!ok) return super.onKeyUp(keyCode, event)
        if (event.isTracking && !event.isCanceled) abrir()
        return true
    }

    override fun performClick(): Boolean { super.performClick(); abrir(); return true }

    private fun abrir() {
        val it = itemAtual() ?: return
        aoSom?.invoke(SonsCruz.Som.ABRIR)
        apertar()
        it.abrir()
    }

    private fun andarPrateleira(d: Int) {
        val n = cat + d
        if (n !in prats.indices) { if (repeticao == 0) aoSom?.invoke(SonsCruz.Som.BORDA); return }
        if (repeticao < CrossMeasures.REPETICAO_RAPIDA || repeticao % CrossMeasures.SOM_A_CADA == 0) aoSom?.invoke(SonsCruz.Som.GRUPO)
        cat = n
        amortece = MolaViews.AMORTECE_SALTO
        posicionar(animar = true); avisarMudanca()
    }

    private fun andarItem(d: Int) {
        val p = prats.getOrNull(cat) ?: return
        val n = indiceSel(p) + d
        if (n !in p.itens.indices) { if (repeticao == 0) aoSom?.invoke(SonsCruz.Som.BORDA); return }
        if (repeticao < CrossMeasures.REPETICAO_RAPIDA || repeticao % CrossMeasures.SOM_A_CADA == 0) aoSom?.invoke(SonsCruz.Som.ANDAR)
        sel[p.id] = p.itens[n].id
        amortece = MolaViews.AMORTECE
        posicionar(animar = true); avisarMudanca()
    }

    /** O "aperto" do OK: a capa encolhe e volta, no mesmo quadro do toque. */
    private fun apertar() {
        val v = viewAtual()?.capa ?: return
        if (MolaViews.semAnimacao(this)) return
        v.animate().cancel()
        v.animate().scaleX(APERTO).scaleY(APERTO).setDuration(APERTO_MS).withEndAction {
            v.animate().scaleX(1f).scaleY(1f).setDuration(APERTO_MS * 2).start()
        }.start()
    }

    private fun viewAtual(): ItemView? = prats.getOrNull(cat)?.let { p -> viewsItem[p.id]?.getOrNull(indiceSel(p)) }

    private fun avisarMudanca() {
        val p = prats.getOrNull(cat) ?: return
        val i = itemAtual() ?: return
        aoMudar?.invoke(p, i)
        anunciar()
    }

    // ------------------------------------------------------------------ desenho

    // Como cada prateleira e cada item são feitos e preenchidos fica em CruzOuvirViews.kt; onde cada um fica
    // (posicionar, jeito Barra, recolher) em CruzOuvirLayout.kt.

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        mola.pararTudo()
    }

    // ------------------------------------------------------------------ TalkBack

    private fun anunciar() {
        val p = prats.getOrNull(cat) ?: return
        val i = itemAtual() ?: return
        contentDescription = listOf(titulo.text.toString(), p.nome, i.nome, i.sub.replace('\n', ' '), posicao.text.toString())
            .filter { it.isNotEmpty() }.joinToString(", ")
        if (isFocused) sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = android.widget.Button::class.java.name
        info.isClickable = true
    }
}
