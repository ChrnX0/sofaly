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
import br.paulo.tvlauncher.home.CrossRhythm
import br.paulo.tvlauncher.home.HomeCruz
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
 * fundo da tela. Medidas e fontes são as da HomeCruz (constantes públicas de lá), para as duas telas baterem.
 *
 * Desempenho: as views de uma prateleira só são criadas quando ela ganha o foco pela 1ª vez; quem não aparece fica GONE
 * (não mede nem desenha); cada tecla só anima translação, alfa e escala. A posição da música ([tempo]) muda só o texto
 * de largura fixa e a barra do cartão, sem refazer o layout da tela.
 */
class CruzOuvir(ctx: Context, private val fonte: Typeface, private val fonteForte: Typeface) : FrameLayout(ctx) {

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
        /** O [Item.abrir] de quem só informa ("nenhuma recente ainda"): nas Fileiras ele não pega o foco. */
        val NADA: () -> Unit = {}
        // Fileiras (dp): onde começam (abaixo do título e do cartão "Tocando agora"), o lado da caixa e o vão entre cartões.
        private const val FIL_TOPO = 216
        private const val FIL_LADO = 124
        private const val FIL_VAO = 20
        private const val FIL_INFO_L = 430
        private const val NEUTRO = Estilo.GRAFITE_QUADRO   // grafite quente: o quadro da capa sem foto
        // Geometria da HomeCruz (dp numa tela de 960 x 540): o mesmo lugar da linha, da coluna e das prateleiras.
        private val LINHA get() = HomeCruz.LINHA
        private val COLUNA get() = HomeCruz.COLUNA
        private val CAPA get() = HomeCruz.ICONE_A          // capa quadrada de 94 dp no item escolhido
        private val CAT get() = HomeCruz.CAT_A             // ícone da prateleira na linha (70 dp)
        private val ESCALA_PEQUENO get() = HomeCruz.ESCALA_PEQUENO
        private val PASSO_COLUNA get() = HomeCruz.PASSO_COLUNA
        private val VAO_ESCOLHIDO get() = HomeCruz.VAO_ESCOLHIDO
        private val VAO_CIMA get() = HomeCruz.VAO_CIMA
        private val CAT_ESQUERDA get() = HomeCruz.CAT_ESQUERDA
        private val CAT_DIREITA get() = HomeCruz.CAT_DIREITA
        private val PASSO_CATS get() = HomeCruz.PASSO_CATS
        private val ROTULO_Y get() = HomeCruz.ROTULO_Y
        private const val ROTULO_VAO = 40f   // do topo do item escolhido ao topo do nome da prateleira, quando nada há acima
        private val TEXTO_MAX get() = HomeCruz.TEXTO_MAX
        private val SUB_LINHAS get() = HomeCruz.SUB_LINHAS
        private val SUB_SOBRA get() = HomeCruz.SUB_SOBRA
        private val TELA_L get() = HomeCruz.TELA_L
        private val PONTO get() = HomeCruz.PONTO
        private val LARGURA_ITEM get() = HomeCruz.LARGURA_ITEM
        /** O nome do escolhido em até 2 linhas, e a sobra embaixo para a 2ª (dp). */
        const val NOME_LINHAS = 2
        /** Largura do nome de uma prateleira de lado: o vão entre dois ícones vizinhos, menos uma folga. */
        val ROTULO_CAT get() = (PASSO_CATS - 8).toInt()
        const val NOME_SOBRA = 44
        private val ALFA_COLUNA get() = HomeCruz.ALFA_COLUNA

        // Cartão "Tocando agora" (canto de cima à direita, acima da linha das prateleiras: termina antes de y = 200).
        const val CARTAO_X = 500f
        const val CARTAO_Y = 30f
        const val CARTAO_CAPA = 120
        const val CARTAO_TEXTO = 296     // largura do texto à esquerda da capa
        const val FONTE_CARTAO_TITULO = 21f
        const val FONTE_CARTAO = 18f
        const val FONTE_TITULO = 32f     // nome da tela ("Rádio"); era 26 e perdia para o rótulo laranja (crítica 19/11/2026)
        const val ONDA_MS = HomeCruz.ONDA_MS
        const val ONDA_MAX_MS = HomeCruz.ONDA_MAX_MS
        const val APERTO = HomeCruz.APERTO
        const val APERTO_MS = HomeCruz.APERTO_MS
        /** Arte do fundo: baixada bem pequena (32 px) e esticada; o próprio esticar já desfoca, sem custo de GPU. */
        const val ARTE_LADO = 32
        const val ARTE_ALFA = 0.24f
        /** Largura (dp) do véu que escurece a coluna à esquerda. */
        const val VEU_ESQUERDA = 600

        // Jeito Barra (dp numa tela de 960 x 540): a fileira embaixo, acima das dicas, como a barra da HOME.
        private const val TELA_A = 540f
        private val BARRA_X get() = Estilo.MARGEM_LATERAL.toFloat()
        private val BARRA_Y get() = TELA_A - 68f - CAPA / 2f   // centro da fileira: a base dela 68 dp acima do fim da tela
        private const val BARRA_VAO = 22f
        private const val BARRA_ESCALA = 0.78f
        private const val BARRA_ALFA = 0.8f
        private const val BARRA_SALTO = 70f       // quanto a prateleira vizinha fica acima/abaixo, para entrar deslizando
        private const val BARRA_TEXTO_L = 620     // largura do bloco de texto (não chega ao cartão "Tocando agora")
        private const val BARRA_TEXTO_VAO = 18f   // do bloco de texto ao topo da fileira
    }

    /**
     * Jeito Barra (coerência das telas, 24/11/2026; ScreenStyle.STRIP): a mesma leitura da HOME de barra única. Os itens
     * da prateleira viram uma FILEIRA embaixo (◀ ▶ andam), ▲ ▼ trocam a prateleira, e o nome do grupo, do item e a
     * informação dele ficam na linha acima da fileira. Decidido ao criar a tela.
     */
    private val barra = br.paulo.tvlauncher.home.ScreenStyle.barra(ctx)
    private var barraBloco: LinearLayout? = null
    private var barraGrupo: TextView? = null
    private var barraNome: TextView? = null
    private var barraSub: TextView? = null

    /**
     * Fileiras (Paulo, 26/11/2026: "olha absolutamente todas as telas e padroniza", "tudo entra"): com a HOME nas Fileiras
     * (o jeito de fábrica, [br.paulo.tvlauncher.home.BottomBar.rows]), Rádio, Podcasts e Jogos viram o mesmo desenho:
     * uma fileira de cartões por prateleira, a caixa com a capa, o nome embaixo, foco creme ([Estilo.focarCartao]).
     * ◀ ▶ andam na fileira, ▲ ▼ trocam de fileira e voltam ao cartão em que a pessoa estava nela. Decidido ao criar a tela.
     */
    private val fileiras = br.paulo.tvlauncher.home.BottomBar.rows(ctx)
    private var filRolagem: android.widget.ScrollView? = null
    private var filLista: LinearLayout? = null
    private var filInfoNome: TextView? = null
    private var filInfoSub: TextView? = null
    private val filCartoes = ArrayList<List<View?>>()
    private val filCabecas = ArrayList<View>()          // o nome de cada fileira: a rolagem para nele   // [fileira][item]: null = item só de leitura (não pega o foco)
    private var filCalado = false                       // foco posto pelo código: sem som

    var aoMudar: ((Prateleira, Item) -> Unit)? = null
    /** Som de cada passo ([SonsCruz]); quem usa decide se toca (a tela não pia por cima da música). */
    var aoSom: ((SonsCruz.Som) -> Unit)? = null

    private var prats: List<Prateleira> = emptyList()
    private var cat = 0
    private val sel = HashMap<String, String>()        // prateleira -> item escolhido (pelo id: a lista muda)
    private val viewsCat = ArrayList<View>()
    private val viewsItem = HashMap<String, List<ItemView>>()   // criadas sob demanda
    private var assinatura: List<String>? = null
    private val mola = MolaViews(this)
    private val dm = resources.displayMetrics
    private fun dp(v: Float) = v * dm.density
    private fun dpi(v: Int) = (v * dm.density + 0.5f).toInt()
    private var amortece = MolaViews.AMORTECE

    private val arte: ImageView
    private val veu: ColumnVeil
    /** Para onde a arte do fundo está indo (0 = sem arte): o véu só entra no fundo sem arte. */
    private var arteAlvo = 0f
    /** Peças desligadas pelo adb para medir (ListenDebug); vazio no uso normal. */
    private val pecas: Set<String>
    private val pintarVeu: (android.graphics.Canvas, Float, Float) -> Unit = { c, w, h -> ColumnVeil.pintar(c, w, h, dpi(VEU_ESQUERDA)) }
    private val titulo: TextView
    private val rotulo: TextView
    private val cabecalho: LinearLayout
    private var tocandoAgora: Tocando? = null
    private val posicao: TextView
    private val cartao: LinearLayout
    private val cartaoCapa: CapaOuvir
    private val cartaoRotulo: TextView
    private val cartaoTitulo: TextView
    private val cartaoLinhas: TextView
    private val cartaoBarra: Barra
    private val cartaoTempo: TextView
    private val dicas: LinearLayout

    private inner class ItemView(val raiz: LinearLayout, val capa: CapaOuvir, val nome: TextView, val sub: TextView, val ponto: View) {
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, HomeCruz.FONTE_ROTULO); setTextColor(Estilo.TEXTO_2); typeface = fonteForte
            includeFontPadding = false; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            // No lugar fixo de cima o nome fica na altura do cartão da direita: não passa do começo dele.
            maxWidth = dpi((CARTAO_X - 16f - (COLUNA - CAPA / 2f)).toInt())
            setShadowLayer(dp(6f), 0f, 0f, 0x99000000.toInt())
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        posicao = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, HomeCruz.FONTE_POSICAO); setTextColor(HomeCruz.COR_SUB); typeface = fonte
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, FONTE_CARTAO); setTextColor(HomeCruz.COR_SUB); typeface = fonte
            maxLines = 2; includeFontPadding = false; setLineSpacing(dp(2f), 1f)
            setShadowLayer(dp(6f), 0f, 0f, 0x99000000.toInt())
        }
        cartaoBarra = Barra(ctx)
        cartaoTempo = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, FONTE_CARTAO); setTextColor(HomeCruz.COR_SUB); typeface = fonte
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
        if (fileiras) montarFileiras(ctx)
        setOnFocusChangeListener { _, _ -> posicionar(animar = false); anunciar() }
        // Medição (#714): peças desligadas pelo adb (ListenDebug); sem arquivo, nada muda.
        pecas = ListenDebug.desligadas(ctx)
        if (pecas.isNotEmpty()) viewTreeObserver.addOnGlobalLayoutListener { ListenDebug.aplicar(this, pecas, arte, veu) }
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
    fun definir(novas: List<Prateleira>, focar: Pair<String, String?>? = null) {
        if (fileiras) { definirFileiras(novas, focar); return }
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
        if (fileiras) { focarCartao(); atualizarInfo(); avisarMudanca(); return true }
        posicionar(animar); avisarMudanca()
        return true
    }

    fun itemAtual(): Item? = prats.getOrNull(cat)?.let { p -> p.itens.firstOrNull { it.id == sel[p.id] } ?: p.itens.firstOrNull() }
    fun prateleiraAtual(): Prateleira? = prats.getOrNull(cat)
    private fun indiceSel(p: Prateleira): Int = p.itens.indexOfFirst { it.id == sel[p.id] }.coerceAtLeast(0)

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
        cartaoRotulo.setTextColor(if (t.pausado) HomeCruz.COR_SUB else Estilo.ACENTO)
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
        val fundir = junto && arteAlvo == 0f && arte.alpha == 0f && vidro != null && cabe && "veu" !in pecas
        vidro?.sobre = if (fundir) pintarVeu else null
        veu.visibility = if (fundir || "veu" in pecas) View.GONE else View.VISIBLE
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

    private fun mostrarCartao(animar: Boolean) {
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
        if (repeticao < HomeCruz.REPETICAO_RAPIDA || repeticao % HomeCruz.SOM_A_CADA == 0) aoSom?.invoke(SonsCruz.Som.GRUPO)
        cat = n
        amortece = MolaViews.AMORTECE_SALTO
        posicionar(animar = true); avisarMudanca()
    }

    private fun andarItem(d: Int) {
        val p = prats.getOrNull(cat) ?: return
        val n = indiceSel(p) + d
        if (n !in p.itens.indices) { if (repeticao == 0) aoSom?.invoke(SonsCruz.Som.BORDA); return }
        if (repeticao < HomeCruz.REPETICAO_RAPIDA || repeticao % HomeCruz.SOM_A_CADA == 0) aoSom?.invoke(SonsCruz.Som.ANDAR)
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

    /**
     * Corta [texto] para caber em [linhas] na largura [largura] SEM reticências do layout: a parte (linha do texto) mais
     * comprida perde o fim primeiro, com "…" escrito no próprio texto. Era a regra da HOME (até 18/11/2026, quando a HOME passou a uma linha só), com
     * largura e linhas livres, porque aqui o nome também quebra em duas e o cartão tem outra largura.
     */
    private fun caber(texto: String, tv: TextView, largura: Int, linhas: Int): String {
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
    private fun caberPalavra(tv: TextView, nome: String) {
        tv.text = nome
        var sp = HomeCruz.FONTE_CATEGORIA
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        fun maior() = nome.split(' ', '\n').maxOfOrNull { tv.paint.measureText(it) } ?: 0f
        while (sp > 15f && maior() > dpi(ROTULO_CAT)) {
            sp -= 0.5f; tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        }
    }

    // Ícone e nome lado a lado, sem se cobrir: a transparência vai em cada desenho, sem camada fora da tela (saveLayer)
    // a cada quadro. Mesma correção da HomeCruz (#319); medido na Sala 21/11/2026: aqui o quadro levava p50 32 ms.
    private fun criarCategoria(p: Prateleira): View = object : LinearLayout(context) {
        override fun hasOverlappingRendering() = false
    }.apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(ImageView(context).apply { setImageDrawable(IconeOuvir(p.icone)) }, LinearLayout.LayoutParams(dpi(CAT), dpi(CAT)))
        addView(TextView(context).apply {
            text = p.nome
            setTextSize(TypedValue.COMPLEX_UNIT_SP, HomeCruz.FONTE_CATEGORIA)
            setTextColor(HomeCruz.COR_CATEGORIA)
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

    /** As views da prateleira [j], criadas na 1ª vez que ela aparece (recolhidas no ícone dela, invisíveis). */
    private fun garantirItens(j: Int): List<ItemView> {
        val p = prats[j]
        viewsItem[p.id]?.let { return it }
        val vs = p.itens.map { item ->
            criarItem().also { v ->
                preencher(v, item)
                addView(v.raiz, indexOfChild(cartao), LayoutParams(dpi(LARGURA_ITEM), dpi(CAPA + SUB_SOBRA + NOME_SOBRA)))
                if (barra) mola.mover(v.raiz, dp(BARRA_X), dp(BARRA_Y - CAPA / 2f + (j - cat) * BARRA_SALTO), 0f, BARRA_ESCALA, animar = false)
                else {
                    val cx = cxPrateleira(j - cat)
                    mola.mover(v.raiz, dp(cx - CAPA * ESCALA_PEQUENO / 2f), dp(LINHA - CAPA / 2f), 0f, ESCALA_PEQUENO, animar = false)
                }
            }
        }
        viewsItem[p.id] = vs
        return vs
    }

    private fun criarItem(): ItemView {
        val capa = CapaOuvir(context).apply { fonte(fonteForte) }
        val nome = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, HomeCruz.FONTE_ESCOLHIDO)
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, HomeCruz.FONTE_SUB)
            setTextColor(HomeCruz.COR_SUB)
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
            setPaddingRelative(0, dpi(HomeCruz.TEXTO_TOPO), 0, 0)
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
        return ItemView(raiz, capa, nome, sub, ponto).also { iv ->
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

    private fun preencher(v: ItemView, item: Item) {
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

    private fun cxPrateleira(k: Int): Float = when {
        k == 0 -> COLUNA
        k < 0 -> CAT_ESQUERDA + (k + 1) * PASSO_CATS
        else -> CAT_DIREITA + (k - 1) * PASSO_CATS
    }

    private fun onda(distancia: Int) = minOf(distancia * ONDA_MS, ONDA_MAX_MS)

    /** Põe cada view no lugar do estado atual (animado ou de uma vez). */
    private fun posicionar(animar: Boolean) {
        if (fileiras) return
        if (barra) { posicionarBarra(animar); return }
        val focada = hasFocus() || isFocused
        val semMovimento = MolaViews.semAnimacao(this)
        val p = prats.getOrNull(cat)
        rotulo.text = p?.nome?.replace("\n", " · ").orEmpty()   // régua 22/11/2026: sem maiúsculas   // nome em 2 linhas ("Sua turma\n0 online") vira uma linha no título
        posicao.text = p?.takeIf { it.itens.size > 1 }?.let { context.getString(R.string.cruz_posicao, indiceSel(it) + 1, it.itens.size) }.orEmpty()
        // Sem item acima do escolhido, o nome da prateleira desce para junto dele (pente fino 19/11/2026: ficava um vão
        // grande entre "RECENTES" e o 1º item). Com item acima, volta ao lugar de sempre, acima do vizinho.
        val semCima = p == null || indiceSel(p) == 0
        // Ritmos novos (teste 100%, 24/11/2026): ROTULO_Y caía em cima do vizinho de cima ("Jogados por último" sobre
        // "Play Games"). Igual à tela inicial (HomeCruz.posicionarRotulo): lugar FIXO, 12 dp acima do lugar do vizinho.
        val yRotulo = if (CrossRhythm.atual == CrossRhythm.BEFORE) dp(if (semCima) LINHA - CAPA / 2f - ROTULO_VAO else ROTULO_Y)
            else dp(LINHA - VAO_CIMA - CAPA * ESCALA_PEQUENO / 2f - HomeCruz.ROTULO_VAO) - (if (cabecalho.height > 0) cabecalho.height.toFloat() else dp(30f))
        mola.mover(cabecalho, dp(COLUNA - CAPA / 2f), yRotulo, 1f, 1f, animar, amortece = amortece)
        mostrarCartao(animar)
        for ((j, v) in viewsCat.withIndex()) {
            val k = j - cat
            val cx = cxPrateleira(k)
            val visivel = k != 0 && cx > 30f && cx < TELA_L - 40f
            mola.mover(v, dp(cx - 75f), dp(LINHA - CAT / 2f), if (visivel) 1f else 0f, 1f, animar, onda(kotlin.math.abs(k)), amortece = amortece)
            // Vizinhos parados (Paulo, 30/11/2026, "a+b"): só o ícone em foco faz o gesto, e descansa 30 s entre um e outro.
            // Antes os 4 vizinhos mais próximos também animavam, em revezamento: Rádio parada redesenhava ~22 vezes/s.
            ((v as? ViewGroup)?.getChildAt(0) as? ImageView)?.drawable.let { it as? IconeOuvir }?.animar(false)
        }
        if (p != null) garantirItens(cat)
        for ((j, pr) in prats.withIndex()) {
            val lista = viewsItem[pr.id] ?: continue
            val k = j - cat
            val s = indiceSel(pr)
            val extra = lista.getOrNull(s)?.takeIf { k == 0 }?.let {
                val sub = if (it.sub.visibility == View.VISIBLE) (it.linhas - 1).coerceAtLeast(0) * it.sub.lineHeight else 0
                (sub + (it.linhasNome - 1).coerceAtLeast(0) * it.nome.lineHeight) / dm.density
            } ?: 0f
            for ((i, iv) in lista.withIndex()) {
                val rel = i - s
                val ic = iv.capa.icone as? IconeOuvir
                if (k != 0) {
                    // prateleira fora de foco: os itens se recolhem no ícone dela e somem
                    val cx = cxPrateleira(k)
                    esconder(iv, dp(cx - CAPA * ESCALA_PEQUENO / 2f), dp(LINHA - CAPA / 2f), animar, onda(kotlin.math.abs(rel)))
                    ic?.animar(false)
                    continue
                }
                val cy = when {
                    rel == 0 -> LINHA
                    rel < 0 -> LINHA - VAO_CIMA + (rel + 1) * PASSO_COLUNA
                    else -> LINHA + VAO_ESCOLHIDO + extra + (rel - 1) * PASSO_COLUNA
                }
                val alfa = if (rel == 0) (if (focada) 1f else HomeCruz.ALFA_ESCOLHIDO_FORA) else ALFA_COLUNA[rel] ?: 0f
                val escala = if (rel == 0) 1f else ESCALA_PEQUENO
                val x = if (rel == 0) COLUNA - CAPA / 2f else COLUNA - CAPA * ESCALA_PEQUENO / 2f
                if (alfa == 0f) { esconder(iv, dp(x), dp(cy - CAPA / 2f), animar, onda(kotlin.math.abs(rel)), escala); ic?.animar(false); continue }
                mola.mover(iv.raiz, dp(x), dp(cy - CAPA / 2f), alfa, escala, animar, onda(kotlin.math.abs(rel)), amortece = amortece)
                iv.ponto.alpha = if (rel == 0 && focada) 1f else 0f
                iv.sub.alpha = if (rel == 0) 1f else 0f
                ic?.animar(rel == 0 && focada && !semMovimento)
                // a capa só é baixada quando o item aparece (uma lista de 60 rádios não baixa 60 logos de uma vez)
                iv.item?.let { if (it.icone == null && it.imagem == null) iv.capa.carregar(it.capa) }
            }
        }
    }

    /**
     * Jeito Barra: o escolhido no começo da fileira, em tamanho cheio; os seguintes menores à direita; os de antes saem
     * pela esquerda. As outras prateleiras ficam guardadas acima/abaixo, invisíveis, e entram deslizando no ▲ ▼.
     */
    private fun posicionarBarra(animar: Boolean) {
        val focada = hasFocus() || isFocused
        val semMovimento = MolaViews.semAnimacao(this)
        val p = prats.getOrNull(cat)
        mostrarCartao(animar)
        for (v in viewsCat) { v.alpha = 0f; v.visibility = View.INVISIBLE }
        if (p != null) garantirItens(cat)
        val atual = itemAtual()
        barraGrupo?.text = p?.nome?.replace("\n", " · ").orEmpty()
        barraNome?.text = atual?.nome?.replace("\n", " ").orEmpty()
        barraSub?.let { t ->
            val sub = atual?.sub?.replace("\n", " ·\u00A0").orEmpty()
            t.text = sub; t.visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
        }
        barraBloco?.alpha = if (focada) 1f else HomeCruz.ALFA_ESCOLHIDO_FORA
        val passo = CAPA * BARRA_ESCALA + BARRA_VAO
        for ((j, pr) in prats.withIndex()) {
            val lista = viewsItem[pr.id] ?: continue
            val k = j - cat
            val s = indiceSel(pr)
            for ((i, iv) in lista.withIndex()) {
                val rel = i - s
                val ic = iv.capa.icone as? IconeOuvir
                val x = when {
                    rel == 0 -> BARRA_X
                    rel > 0 -> BARRA_X + CAPA + BARRA_VAO + (rel - 1) * passo
                    else -> BARRA_X + rel * passo
                }
                val y = BARRA_Y - CAPA / 2f + k * BARRA_SALTO
                val escala = if (rel == 0) 1f else BARRA_ESCALA
                val visivel = k == 0 && rel >= 0 && x < TELA_L
                if (!visivel) { esconder(iv, dp(x), dp(y), animar, onda(kotlin.math.abs(rel)), escala); ic?.animar(false); continue }
                val alfa = if (rel == 0) (if (focada) 1f else HomeCruz.ALFA_ESCOLHIDO_FORA) else BARRA_ALFA
                mola.mover(iv.raiz, dp(x), dp(y), alfa, escala, animar, onda(rel), amortece = amortece)
                iv.ponto.alpha = 0f
                ic?.animar(rel == 0 && focada && !semMovimento)
                iv.item?.let { if (it.icone == null && it.imagem == null) iv.capa.carregar(it.capa) }
            }
        }
    }

    /** Item que não aparece: anda até o lugar dele invisível e, já invisível, sai do layout (GONE: não mede nem desenha). */
    private fun esconder(iv: ItemView, x: Float, y: Float, animar: Boolean, atraso: Long, escala: Float = ESCALA_PEQUENO) {
        val r = iv.raiz
        if (r.visibility == View.GONE) return
        if (r.visibility == View.INVISIBLE && r.alpha == 0f) { r.visibility = View.GONE; return }
        mola.mover(r, x, y, 0f, escala, animar, atraso, amortece = amortece)
    }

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

    // ------------------------------------------------------------------ Fileiras

    /** O alto da tela nas Fileiras: título no lugar de sempre, e embaixo dele o nome e a informação do cartão em foco. */
    private fun montarFileiras(ctx: Context) {
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        cabecalho.visibility = View.GONE
        titulo.translationX = dp(Estilo.MARGEM_LATERAL.toFloat()); titulo.translationY = dp(Estilo.MARGEM_VERTICAL + 9f)
        val nome = Estilo.texto(ctx, Estilo.Papel.TITULO).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; typeface = fonteForte }
        val sub = Estilo.texto(ctx, Estilo.Papel.CORPO).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setTextColor(Estilo.TEXTO_2) }
        for (t in listOf(nome, sub)) t.setShadowLayer(dp(6f), 0f, 0f, 0x99000000.toInt())
        val info = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(nome, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(sub, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(6) })
        }
        addView(info, indexOfChild(cartao), LayoutParams(dpi(FIL_INFO_L), LayoutParams.WRAP_CONTENT).apply {
            marginStart = dpi(Estilo.MARGEM_LATERAL); topMargin = dpi(Estilo.MARGEM_VERTICAL + 64)
        })
        val lista = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            // Embaixo, uma tela de folga: até a última fileira sobe para o lugar fixo do foco (o alto da área).
            setPaddingRelative(dpi(Estilo.MARGEM_LATERAL), dpi(8), 0, dpi(400))
        }
        // ▲ ▼ ficam com o [focusSearch] daqui (fileira lembrada, pula a que só informa). O ScrollView comum tratava a tecla
        // sozinho (FocusFinder dentro dele) e, com a fileira de cima longe da tela (ex.: "Perto" carregando no meio),
        // rolava uma página em vez de andar o foco (visto na Sala, 26/11/2026).
        val rolagem = object : android.widget.ScrollView(ctx) {
            override fun executeKeyEvent(event: KeyEvent): Boolean =
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) false
                else super.executeKeyEvent(event)
        }.apply {
            isVerticalScrollBarEnabled = false; isFillViewport = true
            // Recorta: a fileira que rola para cima some na borda, não passa por baixo do título e do "Tocando agora".
            clipChildren = true; clipToPadding = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isFocusable = false
            addView(lista, FrameLayout.LayoutParams(-1, -2))
        }
        // Moldura que recorta: a CruzOuvir não recorta os filhos (a cruz desenha fora dos lugares), então quem rola para
        // cima passaria por baixo do título. Com a moldura (clipChildren), a rolagem some na borda de cima.
        val moldura = FrameLayout(ctx).apply { clipChildren = true; addView(rolagem, FrameLayout.LayoutParams(-1, -1)) }
        addView(moldura, indexOfChild(cartao), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { topMargin = dpi(FIL_TOPO) })
        filRolagem = rolagem; filLista = lista; filInfoNome = nome; filInfoSub = sub
    }

    /** O [definir] das Fileiras: mesmos ids = troca textos e capas no lugar (o foco fica); senão refaz as fileiras. */
    private fun definirFileiras(novas: List<Prateleira>, focar: Pair<String, String?>?) {
        val sig = novas.flatMap { p -> listOf("#" + p.id) + p.itens.map { it.id } }
        val antesItem = itemAtual()
        if (sig == assinatura && focar == null) {
            prats = novas
            for ((j, p) in novas.withIndex()) p.itens.forEachIndexed { i, it -> filCartoes.getOrNull(j)?.getOrNull(i)?.let { v -> preencherCartao(v, it) } }
            atualizarInfo()
            val agora = itemAtual()
            if (agora != null && (antesItem?.nome != agora.nome || antesItem.sub != agora.sub)) avisarMudanca()
            return
        }
        val tinhaFoco = hasFocus()
        val antesPrat = prats.getOrNull(cat)?.id
        val antesIdx = cat
        val antigas = prats
        prats = novas
        assinatura = sig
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
        montarLinhas()
        // Foco: quem já tinha, quem pediu (resultado de busca), ou a tela recém-aberta (nada mais na janela com foco).
        if (tinhaFoco || focar != null || rootView?.findFocus() == null) focarCartao()
        atualizarInfo()
        avisarMudanca()
    }

    private fun montarLinhas() {
        val lista = filLista ?: return
        lista.removeAllViews()
        filCartoes.clear()
        filCabecas.clear()
        for ((j, p) in prats.withIndex()) {
            val cabeca = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(context).apply {
                    setImageDrawable(IconeOuvir(p.icone).apply { colorFilter = android.graphics.PorterDuffColorFilter(IconeOuvir.corEmRepouso(p.icone, Estilo.TEXTO_2), android.graphics.PorterDuff.Mode.SRC_IN) })
                }, LinearLayout.LayoutParams(dpi(20), dpi(20)).apply { marginEnd = dpi(10) })
                addView(Estilo.texto(context, Estilo.Papel.CORPO, p.nome.replace("\n", " · ")).apply { setTextColor(Estilo.TEXTO_2); maxLines = 1 })
            }
            lista.addView(cabeca, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { if (j > 0) topMargin = dpi(26) })
            filCabecas += cabeca
            val fila = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false; clipToPadding = false
                setPaddingRelative(0, dpi(12), dpi(Estilo.MARGEM_LATERAL), dpi(4))
            }
            val cartoes = p.itens.mapIndexed { i, item ->
                val v = criarCartao(j, i, item)
                fila.addView(v, LinearLayout.LayoutParams(dpi(FIL_LADO), LayoutParams.WRAP_CONTENT).apply { if (i > 0) marginStart = dpi(FIL_VAO) })
                v.takeIf { it.isFocusable }
            }
            filCartoes += cartoes
            lista.addView(android.widget.HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
                clipChildren = false; clipToPadding = false; isFocusable = false
                addView(fila)
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private class Cartao(val caixa: FrameLayout, val capa: CapaOuvir, val icone: ImageView, val nome: TextView)

    private fun criarCartao(j: Int, i: Int, item: Item): View {
        val capa = CapaOuvir(context).apply { fonte(fonteForte) }
        val icone = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val caixaV = FrameLayout(context).apply {
            background = Estilo.caixa(context)
            setPaddingRelative(dpi(4), dpi(4), dpi(4), dpi(4))   // a borda creme do foco aparece em volta da capa
            addView(capa, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(icone, FrameLayout.LayoutParams(dpi(40), dpi(40), Gravity.CENTER))
        }
        val nome = Estilo.texto(context, Estilo.Papel.CORPO).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setTextColor(Estilo.TEXTO_2) }   // 3 linhas: nome de podcast inteiro
        Estilo.semPartirPalavra(nome)
        val pid = prats[j].id
        val so = item.abrir === NADA && item.opcoes == null
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            addView(caixaV, LinearLayout.LayoutParams(dpi(FIL_LADO), dpi(FIL_LADO)))
            addView(nome, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(10) })
            tag = Cartao(caixaV, capa, icone, nome)
            preencherCartao(this, item)
            if (so) { alpha = 0.7f; return@apply }   // só informa: não pega o foco (o OK nele não faria nada)
            isFocusable = true; isClickable = true; isLongClickable = true
            setOnClickListener { atual(pid, i)?.let { aoSom?.invoke(SonsCruz.Som.ABRIR); apertarCartao(caixaV); it.abrir() } }
            setOnLongClickListener { atual(pid, i)?.opcoes?.let { it(); true } ?: false }
            setOnFocusChangeListener { _, foco ->
                Estilo.focarCartao(caixaV, nome, foco)
                pintarIcone(icone, foco)
                capa.corLetra = if (foco) Estilo.corIconeNoFoco(context) else null   // iniciais laranja no foco, como o ícone
                if (!foco) return@setOnFocusChangeListener
                rolarPara(j)
                val trocouFila = cat != j
                cat = j; prats.getOrNull(j)?.itens?.getOrNull(i)?.let { sel[pid] = it.id }
                if (!filCalado) aoSom?.invoke(if (trocouFila) SonsCruz.Som.GRUPO else SonsCruz.Som.ANDAR)
                atualizarInfo(); mostrarCartao(isAttachedToWindow && !MolaViews.semAnimacao(this@CruzOuvir)); avisarMudanca()
            }
        }
    }

    /** A fileira em foco fica sempre no alto da área (o foco parado das Fileiras da HOME): a de cima não aparece cortada. */
    private fun rolarPara(j: Int) {
        val r = filRolagem ?: return
        r.post {
            val y = (filCabecas.getOrNull(j)?.top ?: return@post) - dpi(8)
            if (MolaViews.semAnimacao(this)) r.scrollTo(0, y) else r.smoothScrollTo(0, y)
        }
    }

    /** O item de agora na posição do cartão (a lista pode ter sido trocada no lugar, com textos e ações novos). */
    private fun atual(pid: String, i: Int): Item? = prats.firstOrNull { it.id == pid }?.itens?.getOrNull(i)

    private fun pintarIcone(v: ImageView, foco: Boolean) =
        v.setColorFilter(when {
            foco && !manterCorNoFoco(v) -> Estilo.corIconeNoFoco(context)
            else -> (v.drawable as? IconeOuvir)?.let { IconeOuvir.corEmRepouso(it.tipo, Estilo.TEXTO_2) } ?: Estilo.TEXTO_2
        })

    /** Nos temas de ícone colorido o ícone fica na cor dele também no foco, salvo quando o foco é uma placa clara. */
    private fun manterCorNoFoco(v: ImageView): Boolean =
        v.drawable is IconeOuvir && !Estilo.focoEscurece(context) &&
            br.paulo.tvlauncher.settings.SystemLook.atual.let { it.iconeColorido || it.iconeEmAzulejo } && !Estilo.altoContraste

    private fun preencherCartao(v: View, item: Item) {
        val c = v.tag as? Cartao ?: return
        if (c.nome.text.toString().replace("\u200B", "") != item.nome) c.nome.text = item.nome
        v.contentDescription = listOf(item.nome, item.sub.replace('\n', ' ')).filter { it.isNotEmpty() }.joinToString(". ")
        // Com capa (logo, capa do podcast, ícone do jogo, iniciais/bandeira): a capa enche a caixa. Só ícone (Pausar,
        // Buscar...): o ícone de linha no meio da caixa de vidro, creme, laranja no foco (o mesmo do [Estilo.cartao]).
        // Sem foto, o quadro é grafite neutro (nunca azulado, nem a cor de cada item): a caixa de vidro de todo o sistema.
        val comCapa = item.imagem != null || item.capa.isNotEmpty() || item.monograma.isNotEmpty() || item.icone == null
        c.capa.visibility = if (comCapa) View.VISIBLE else View.GONE
        c.icone.visibility = if (comCapa) View.GONE else View.VISIBLE
        if (comCapa) {
            c.capa.icone = null
            c.capa.cor = NEUTRO; c.capa.monograma = item.monograma; c.capa.cobrir = item.cobrir; c.capa.progresso = item.progresso
            if (item.imagem != null) c.capa.mostrar(item.imagem) else if (item.capa.isNotEmpty()) c.capa.carregar(item.capa, FIL_LADO * 2)
            c.capa.invalidate()
        } else if ((c.icone.drawable as? IconeOuvir)?.tipo != item.icone) {
            c.icone.setImageDrawable(IconeOuvir(item.icone!!))
            pintarIcone(c.icone, v.isFocused)
        }
    }

    private fun apertarCartao(v: View) {
        if (MolaViews.semAnimacao(this)) return
        v.animate().cancel()
        v.animate().scaleX(APERTO).scaleY(APERTO).setDuration(APERTO_MS).withEndAction {
            v.animate().scaleX(Estilo.ESCALA_CARD).scaleY(Estilo.ESCALA_CARD).setDuration(APERTO_MS * 2).start()
        }.start()
    }

    private fun atualizarInfo() {
        val i = itemAtual()
        filInfoNome?.text = i?.nome.orEmpty()
        // "·" preso à palavra seguinte: a linha não termina mais em " · " na quebra (fotos com dados, 27/11/2026).
        filInfoSub?.text = i?.sub?.replace("\n", " ·\u00A0").orEmpty()
    }

    /** Põe o foco no cartão lembrado da fileira atual (ou no 1º que pega foco). */
    private fun focarCartao(): Boolean {
        val v = cartaoDe(cat, prats.getOrNull(cat)?.let { indiceSel(it) } ?: 0) ?: filCartoes.asSequence().flatten().firstOrNull { it != null } ?: return false
        filCalado = true
        val ok = v.requestFocus()
        filCalado = false
        return ok
    }

    /** O cartão (j, i) se pega foco; senão o mais perto dele na mesma fileira. */
    private fun cartaoDe(j: Int, i: Int): View? {
        val l = filCartoes.getOrNull(j) ?: return null
        if (l.getOrNull(i) != null) return l[i]
        return l.withIndex().filter { it.value != null }.minByOrNull { Math.abs(it.index - i) }?.value
    }

    override fun requestFocus(direction: Int, previouslyFocusedRect: android.graphics.Rect?): Boolean =
        if (fileiras && filCartoes.isNotEmpty()) focarCartao() else super.requestFocus(direction, previouslyFocusedRect)

    /**
     * Andar nas Fileiras com o controle: ◀ ▶ dentro da fileira (sem pular para a de baixo), ▲ ▼ de fileira em fileira,
     * voltando ao cartão em que a pessoa estava nela (como as Fileiras da HOME). Na beira, o som de borda e fica.
     */
    override fun focusSearch(focused: View?, direction: Int): View? {
        if (!fileiras || focused == null) return super.focusSearch(focused, direction)
        val j = filCartoes.indexOfFirst { l -> l.any { it === focused } }
        if (j < 0) return super.focusSearch(focused, direction)
        val i = filCartoes[j].indexOfFirst { it === focused }
        val alvo: View? = when (direction) {
            View.FOCUS_LEFT -> filCartoes[j].subList(0, i).lastOrNull { it != null }
            View.FOCUS_RIGHT -> filCartoes[j].subList(i + 1, filCartoes[j].size).firstOrNull { it != null }
            View.FOCUS_UP, View.FOCUS_DOWN -> {
                val passo = if (direction == View.FOCUS_UP) -1 else 1
                var k = j + passo
                while (k in filCartoes.indices && filCartoes[k].all { it == null }) k += passo
                prats.getOrNull(k)?.let { cartaoDe(k, indiceSel(it)) }
            }
            else -> return super.focusSearch(focused, direction)
        }
        if (alvo == null) { aoSom?.invoke(SonsCruz.Som.BORDA); return focused }
        return alvo
    }
}
