package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.dpf
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Fontes

/** Id do item "Continuar" no topo de cada mundo: este prefixo + o id do que ele retoma (não repete o id da coluna). */
const val PREFIXO_CONTINUAR = "cont:"

/**
 * O desenho da barra única ([StripHome]): a linha do mundo (ícone de traço, nome e descrição numa linha só, Manrope) e a
 * linha de cards dos apps embaixo. A [HomeCruz] cuida das teclas e do estado e chama [mostrar] a cada passo.
 *
 * Desempenho: os cards de um mundo são criados UMA vez quando o mundo entra; cada ◀ ▶ só anima translationX/Y e alpha.
 * Os banners (a arte de TV de cada app) chegam pelo [bannerDe] só para os cards perto da janela visível.
 * Referências: estudo escolhas-home v2 (aprovado pelo Paulo em 24/11/2026); Projectivy (cards personalizáveis, linha
 * fixa do foco); Apple TV no Mobbin (linha de cards embaixo, título acima).
 */
class StripLayer(ctx: Context) : FrameLayout(ctx) {

    var opcoes: StripHome.Options = StripHome.DEFAULT
        set(v) { if (field != v) { field = v; mundoDesenhado = -1 } }
    /** Banner de TV de um item (só apps); responde depois, na thread principal. null = sem banner, fica o ícone. */
    var bannerDe: ((HomeCruz.Item, (Drawable?) -> Unit) -> Unit)? = null
    /** Avisa (dp) quanto a linha do mundo ocupa do pé da tela até o topo dela; muda com o jeito dos cards (camada dos widgets). */
    var aoMudarBase: ((Float) -> Unit)? = null
    private var baseAvisada = -1f

    internal val dm = resources.displayMetrics
    internal fun dp(v: Float) = context.dpf(v)
    internal fun dpi(v: Float) = (dp(v) + 0.5f).toInt()
    private val curva = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    /** Curva do voo do mundo: entra e sai devagar (ease-in-out suave), sem o arranque da [curva]. */
    private val curvaVoo = PathInterpolator(0.45f, 0f, 0.2f, 1f)
    // Letra das Fileiras (Nunito) desde a pele nova de 28/11/2026: o nome do app em 500, o estado em 300, o mundo em 400.
    internal val forte = Fontes.nunito(ctx, 500)
    internal val media = Fontes.nunito(ctx, 300)
    private val regular = Fontes.nunito(ctx, 400)
    internal val desc2 = 0xB8FFF3E6.toInt()   // creme 72%
    internal val pontoApagado = 0x66FFF3E6    // o " · " entre as partes do estado, creme 40%

    private val trilho = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
    private var trilhoDe: List<CruzLogica.Categoria> = emptyList()
    // Faixa de mundos A (Paulo, 10/12/2026, 09:25Z): o nome de cada mundo SEMPRE ao lado do ícone dele no trilho. Os nomes ficam
    // numa coluna própria ao lado dos ícones, e os dois andam juntos dentro da [faixa] (uma só animação de translationY, como o
    // trilho andava sozinho). Os ícones, o vão do escolhido, o voo e o andar do trilho não mudaram; o conteúdo (linha do mundo
    // e cards) começa depois dos nomes ([margem]) em vez de MARGEM. Desligar para comparar: `home_pecas --es desligar nomes_trilho`.
    private val nomesTrilho = FrameLayout(ctx).apply { clipChildren = false; clipToPadding = false }
    private val faixa = FrameLayout(ctx).apply { clipChildren = false; clipToPadding = false }
    private var nomesDe: List<String> = emptyList()
    private var larguraNomes = 0f
    /** Onde começam a linha do mundo e os cards (dp): depois dos nomes do trilho; sem eles, StripHome.MARGEM como antes. */
    internal var margem = StripHome.MARGEM
        private set
    companion object {
        // 10/12/2026 (Paulo, proposta B só nos tamanhos): ícone 16→24 dp (visível 12→18 com TRILHO_OUTROS); passo continua 22 dp (24 - 2),
        // então o trilho ocupa a mesma altura e o vão do escolhido segue na linha. Cores, alfa, voo e andar não mudaram.
        const val TRILHO_ICONE = 24f; const val TRILHO_VAO = -2f; const val TRILHO_OUTROS = 0.75f
        /** Nome do mundo no trilho: 18 sp (o menor da régua da TV), creme a 70% (o A pedia 78%; o ícone segue a 38%). */
        const val NOME_TRILHO_SP = 18f; const val NOME_TRILHO_ALFA = 0.7f
        /** Começo do nome dentro da faixa: meio do ícone + metade do ícone visível (24 x 0,75) + 8 dp de vão. */
        const val NOME_TRILHO_X = TRILHO_ICONE / 2f + TRILHO_ICONE * TRILHO_OUTROS / 2f + 8f
        const val SOMBRA_NOME = 6f          // raio da sombra dos nomes do trilho (dp)
        const val NOME_TRILHO_MAX = 170f   // nome trocado pela pessoa muito comprido: corta aqui (dp)
        const val NOME_TRILHO_FOLGA = 28f  // do fim do nome mais largo até o conteúdo (dp)
        const val ROTULO_SP = 11f          // nome dentro do card
        const val ICONE_SO = 0.5f          // card nosso com a pele do tema: só o ícone, como o das Fileiras (RowsLayer: cardH * 0.5)
        const val ICONE_LADO = 0.34f       // card nosso: ícone ao lado do nome (fração da altura; 0.42 até a pele de 28/11/2026)
        const val LADO_VAO = 6f            // dp entre o ícone e o nome
        /** Conjuntos de traço de uma cor só (Linha e Símbolo): esses ganham a tinta da placa; o Duotom tem halo e fica. */
        val TRACO_DE_UMA_COR = setOf(IconeCruz.Estilo.LINHA, IconeCruz.Estilo.SIMBOLO)
        const val BRILHO_ESCURO = 0.30f    // "Brilho da cor": quanto da cor do item entra no vidro escuro aceso
        const val BRILHO_BRANCO = 0.16f    // e na placa branca
        const val SO_ICONE = 1.7f          // "só o escolhido": ícone dos outros, sem placa
        const val SO_OUTROS = 0.72f        // "só o escolhido": tamanho dos outros
        const val NOME_FORA_SOBRA = 28f    // o nome embaixo do redondo pode passar um pouco da largura do círculo
        const val FOCO_BORDA = 2f          // borda creme do foco (dp), no lugar do anel laranja
        const val TRILHO_ALFA = 110          // trilho da barra de progresso: cinza claro a 43% (lê no card escuro e no branco)
        const val PROGRESSO_RECUO = 8f       // a barra fica DENTRO do card, longe da borda creme do foco (dp)
        const val PROGRESSO_A = 4f         // barra de progresso dentro do pé do card (dp); era 3, sumia a 3 m (Sala, 30/11/2026)
        const val SELO = 6f                // ponto da etiqueta de novidade (dp)
        const val ETIQUETA_SP = 10f        // palavra da etiqueta de novidade
        const val ETIQUETA_FUNDO = 0xCC141414.toInt()
        const val ETIQUETA_FIO = 0x2EFFFFFF
        const val DESC_MAX = 640f          // o estado não passa disto (dp); o que sobra anda devagar
        const val ROLA_DP_S = 40f          // velocidade do texto andando (dp por segundo)
        const val ROLA_ESPERA = 1800L      // parado no começo e no fim antes de andar / voltar
        // Parado no começo entre uma volta e a seguinte: o texto rola e descansa, como o ícone do mundo (29/11/2026).
        // Com 2 s ele rolava sem parar e a home parada redesenhava a tela inteira 25 a 36 vezes/s (Sala, Ouvir e Jogar).
        const val ROLA_PAUSA = WorldMotion.Motion.DESCANSO_MS
        const val ROLA_SOME = 320L         // some e volta ao começo
    }
    private val linha = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
    private val icone = ImageView(ctx)
    internal val nome = texto(StripHome.FONTE_NOME, regular, DesignTokens.CREAM)
    internal val barrinha = View(ctx).apply { background = GradientDrawable().apply { cornerRadius = dp(1f); setColor(0x59FFF3E6) } }
    // O estado não leva "…" (Paulo, 28/11/2026): o que não cabe espera, anda devagar até o fim, espera, some e volta ao
    // começo ([rolar]). O TextView rola o próprio texto (scrollX) e esmaece a borda da direita enquanto tem mais.
    internal val desc = texto(StripHome.FONTE_DESC, media, desc2).apply {
        ellipsize = null; setHorizontallyScrolling(true); isHorizontalFadingEdgeEnabled = true; setFadingEdgeLength(dpi(32f))
    }
    private val placa = View(ctx)
    internal val anel = View(ctx)

    internal class Card(var item: HomeCruz.Item, val raiz: FrameLayout, val banner: ImageView, val proprio: LinearLayout,
                       val icone: ImageView, val nomeFoco: TextView, val rotulo: TextView?, val fora: TextView?,
                       val fundo: GradientDrawable, val conteudo: Boolean, val own: StripHome.Own?,
                       /** Pele do tema do sistema nos cards nossos (vidro, ícone na cor dele); null = o jeito antigo. */
                       val tema: CardSkin.OwnLook? = null) {
        var pediu = false
        var temBanner = false
        /** O tamanho em que o último desenho deixou o card (em foco ele cresce): é para onde o "aperto" do OK volta. */
        var escala = 1f
        /** A etiqueta de novidade no canto (AO VIVO, TOCANDO...), se houver. */
        var selo: View? = null
    }
    internal val cards = ArrayList<Card>()

    /**
     * Os cards de um mundo que saiu da tela, guardados para a volta (04/12/2026). Antes cada ▲▼ jogava fora os cards do mundo
     * e criava todos de novo (5 views, um fundo e um bitmap 8x8 por card): no Robolectric, 120 trocas de mundo alocavam
     * 14 ms e 783 KB por troca num mundo de 14 cards no Robolectric; guardados, 1,4 ms e 63 KB (StripWorldCacheTest). Só volta
     * o conjunto feito com o mesmo conteúdo ([mesmoCard]: id, nome, o mesmo ícone, progresso e etiqueta), as mesmas opções e o
     * mesmo tema; qualquer diferença refaz como antes. Desligar para comparar: `EXTRAS --es o home_pecas --es desligar guardar_cards`.
     */
    internal class Conjunto(val itens: List<HomeCruz.Item>, val o: StripHome.Options, val look: br.paulo.tvlauncher.settings.SystemLook?,
                           val cards: List<Card>, val barras: HashMap<String, View>)
    internal val guardados = HashMap<CruzLogica.Categoria, Conjunto>()
    internal var catDosCards: CruzLogica.Categoria? = null
    private var mundoDesenhado = -1
    /** As opções com que os cards do mundo atual foram feitos (o jeito do mundo pode ser outro que o geral). */
    internal var opcoesDesenhadas: StripHome.Options? = null
    internal var lookDesenhado: br.paulo.tvlauncher.settings.SystemLook? = null
    internal var formatoDesenhado: StripHome.Format = StripHome.DEFAULT.format
    private var idsDesenhados: List<String> = emptyList()
    internal var avisoAte = 0L
    /** O mundo que a descrição conta: o que volta a aparecer quando um aviso termina. */
    internal var catDesc: HomeCruz.Categoria? = null
    /** Fim do [aviso]: a descrição volta ao que era ("Depois volta ao texto de antes", HomeCruz.naoAbriu). */
    private val fimDoAviso = Runnable { avisoAte = 0L; desc.setTextColor(desc2); catDesc?.let { escreverDesc(it) }; requestLayout() }
    private val linhaAnimando = false   // (25/11/2026) a linha não anda mais inteira: o ícone voa e os textos entram
    /** Quanto movimento a HOME pode ter agora (a [HomeCruz] passa antes de cada desenho; PARADO sem animações). */
    var nivel: MovimentoAdaptativo.Nivel = MovimentoAdaptativo.Nivel.COMPLETO
        set(v) {
            if (field == v) return
            val estavaParado = field == MovimentoAdaptativo.Nivel.PARADO
            field = v
            // O estado que anda agendava a próxima rolagem só quando o texto mudava ou a barra voltava à tela: quem saía de
            // PARADO (juiz dos quadros que rebaixou e o nível que voltou, animações religadas) ficava com o texto parado até
            // o próximo tique. Agora a mudança de nível rearma ou desarma a rolagem na hora.
            if (v == MovimentoAdaptativo.Nivel.PARADO) pararRolagem()
            else if (estavaParado && isShown) rolar()
        }
    /** O último desenho, para refazer no lugar quando a tela muda de tamanho (antes de medir vale 960 x 540). */
    private var ultimo: (() -> Unit)? = null

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w > 0 && h > 0 && (w != ow || h != oh)) post { ultimo?.invoke() }
    }

    /** O ícone vivo só anda com a HOME na tela (um app na frente ou a cruz no lugar da barra: para). */
    @Suppress("SENSELESS_COMPARISON", "UNNECESSARY_SAFE_CALL")
    private fun moverIcone() {
        if (icone == null) return
        val aVista = isShown && windowVisibility == View.VISIBLE
        (icone.drawable as? WorldMotion)?.let { if (aVista && naFrente()) it.start() else it.stop() }
        // os ícones dos cards também param fora da tela; ao voltar, o último desenho liga de novo os que se mexem
        if (!aVista) { pararIcones(); pararRolagem() }
        else { if (cards.isNotEmpty()) post { if (isShown) ultimo?.invoke() }; rolar() }
    }
    /** Janela por cima: ícone e descrição pausam onde estão; ao fechar, seguem dali ([naFrente]). Os cards: HomeCruz. */
    override fun onWindowFocusChanged(temFoco: Boolean) {
        super.onWindowFocusChanged(temFoco)
        val anda = isShown && naFrente()
        (icone.drawable as? WorldMotion)?.let { if (anda) it.start() else it.stop() }
        if (anda) retomarRolagem() else pausarRolagem()
    }
    private fun pararIcones() { for (k in cards) (k.icone.drawable as? IconeCruz)?.animar(false) }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); moverIcone() }
    override fun onVisibilityAggregated(v: Boolean) { super.onVisibilityAggregated(v); moverIcone() }
    // Cada grupo de dentro (linha, trilho, cards, etiquetas) esconde os seus: sem isto, a mudança de um card (andar,
    // layout) virava aviso de mudança da cruz inteira (ReaderQuiet.hideGroups). Caça TalkBack lento, 02/12/2026.
    override fun onViewAdded(child: View) { super.onViewAdded(child); ReaderQuiet.hideGroups(child) }
    override fun onDetachedFromWindow() { (icone.drawable as? WorldMotion)?.stop(); pararIcones(); pararRolagem(); super.onDetachedFromWindow() }

    init {
        clipChildren = false; clipToPadding = false
        trilho.clipChildren = false; trilho.clipToPadding = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        faixa.addView(trilho, LayoutParams(dpi(TRILHO_ICONE), LayoutParams.WRAP_CONTENT))
        faixa.addView(nomesTrilho, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dpi(NOME_TRILHO_X) })
        addView(faixa, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        linha.addView(icone, LinearLayout.LayoutParams(dpi(StripHome.ICONE), dpi(StripHome.ICONE)))
        linha.addView(nome, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dpi(12f) })
        linha.addView(barrinha, LinearLayout.LayoutParams(dpi(1.5f).coerceAtLeast(2), dpi(20f)).apply { marginStart = dpi(14f); marginEnd = dpi(14f) })
        linha.addView(desc, LinearLayout.LayoutParams(-2, -2))
        icone.elevation = 0f
        addView(linha, LayoutParams(-2, dpi(StripHome.LINHA_A)))
        placa.background = GradientDrawable().apply { setColor(0x8C121212.toInt()); setStroke(dpi(1f), 0x1FFFF3E6) }
        placa.visibility = View.GONE
        addView(placa, LayoutParams(0, 0))
        anel.outlineProvider = null
        anel.elevation = dp(14f)
        anel.alpha = 0f
        addView(anel, LayoutParams(0, 0))
        for (v in listOf(nome, barrinha, desc, anel)) fadeLeve(v)
    }

    /**
     * Esmaecer sem camada fora da tela (peça fade_leve do [HomeDrawDebug], ligada de fábrica): o alpha vai para cada
     * filho em vez de a view inteira ir para uma camada e ser colada. Ver o porquê em [HomeDrawDebug.PECAS].
     */
    internal fun fadeLeve(v: View) { if ("fade_leve" !in HomeDrawDebug.desligadas) v.forceHasOverlappingRendering(false) }

    /** A palavra da etiqueta de novidade; "Parou em" não leva (já tem a barra de progresso). */
    internal fun seloDe(sit: CruzLogica.Situacao?): String? {
        if (sit == null || sit.texto.isBlank()) return null
        return when (sit.rotulo) {
            context.getString(R.string.cruz_canto_parou) -> null
            context.getString(R.string.cruz_canto_no_ar) -> context.getString(R.string.strip_selo_ao_vivo)
            else -> sit.rotulo.uppercase()
        }
    }

    /** Etiqueta de vidro: ponto laranja + palavra curta em maiúsculas. */
    internal fun etiqueta(palavra: String) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = Estilo.fundo(context, ETIQUETA_FUNDO, 99, ETIQUETA_FIO)
        setPaddingRelative(dpi(6f), dpi(2f), dpi(7f), dpi(2f))
        addView(View(context).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Estilo.ACENTO) } },
            LinearLayout.LayoutParams(dpi(SELO), dpi(SELO)).apply { marginEnd = dpi(4f) })
        addView(texto(ETIQUETA_SP, forte, DesignTokens.CREAM).apply { setShadowLayer(0f, 0f, 0f, 0); letterSpacing = 0.06f; text = palavra })
    }

    internal fun texto(sp: Float, tf: Typeface, cor: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        typeface = tf
        setTextColor(cor)
        maxLines = 1
        includeFontPadding = false
        // A linha tem 32 dp fixos: com a fonte reserva do japonês/coreano a linha media 71 px numa caixa de 64 e a TextView
        // cortava o próprio desenho (TelasTest em ja/ko, 02/12/2026). A altura da linha passa a ser a da fonte do app.
        isFallbackLineSpacing = false
        setShadowLayer(dp(10f), 0f, dp(1f), 0x8C000000.toInt())
    }

    internal fun largura() = if (width > 0) width / dm.density else 960f
    private fun altura() = if (height > 0) height / dm.density else 540f

    // ------------------------------------------------------------------ desenho

    /**
     * Põe tudo no lugar do estado: mundo [cat] de [cats], app [sel] dele. [direcao] = de onde o mundo veio (-1 de cima,
     * +1 de baixo, 0 = mesmo mundo); [animar] = false põe direto no lugar.
     */
    fun mostrar(cats: List<HomeCruz.Categoria>, cat: Int, sel: Int, focada: Boolean, animar: Boolean, direcao: Int) {
        ultimo = { mostrar(cats, cat, sel, focada, false, 0) }
        selDesc = sel; focadaDesc = focada
        val c = cats.getOrNull(cat) ?: return
        val anima = animar && !semAnimacao()
        val o = opcoesDe(c.cat)
        // trilho: o ícone de cada mundo, pequeno, o atual aceso (24/11/2026, navegação do Projectivy: a pessoa vê de relance
        // onde está e o que vem em cima/embaixo; os pontinhos não diziam qual mundo era qual)
        if (trilho.childCount != cats.size || trilhoDe != cats.map { it.cat }) {
            trilho.removeAllViews()
            trilhoDe = cats.map { it.cat }
            for ((i, k) in cats.withIndex()) trilho.addView(ImageView(context).apply { setImageDrawable(WorldGlyph(k.cat, DesignTokens.CREAM, 2.4f)) },
                LinearLayout.LayoutParams(dpi(TRILHO_ICONE), dpi(TRILHO_ICONE)).apply { topMargin = if (i > 0) dpi(TRILHO_VAO) else 0 })
        }
        if (nomesTrilho.childCount != cats.size || nomesDe != cats.map { it.nome }) {
            nomesTrilho.removeAllViews()
            nomesDe = cats.map { it.nome }
            var maior = 0f
            val sobra = dpi(SOMBRA_NOME + 1f)   // a sombra e o 1 dp que ela desce
            for ((i, k) in cats.withIndex()) {
                // Sombra de 6 dp (a das outras letras é 10): o nome lê sobre a foto sem pesar no desenho quando o trilho anda.
                val t = texto(NOME_TRILHO_SP, regular, DesignTokens.CREAM).apply {
                    text = k.nome; maxWidth = dpi(NOME_TRILHO_MAX) + 2 * sobra; ellipsize = android.text.TextUtils.TruncateAt.END
                    setShadowLayer(dp(SOMBRA_NOME), 0f, dp(1f), 0x8C000000.toInt()); fadeLeve(this)
                    // Letras prontas numa textura: na troca de mundo a faixa anda e o nome esmaece a cada quadro, e o Android
                    // redesenhava as letras em cada posição nova. Na Sala (22/12/2026, #714) esse custo SOMAVA a cada troca, só
                    // na RenderThread (6 → 19 ms por quadro em ~40 s de ▲▼, até 28% dos quadros pulando), e só zerava ao
                    // refazer a HOME; esperar não zerava. Na camada ficou em 6,4 ms. O texto não muda depois de criado, então a
                    // camada é desenhada uma vez. A/B: `home_pecas --es desligar nomes_camada`.
                    // A camada tem o tamanho da view: a sombra, que sai das letras, precisa caber dentro ([sobra], devolvida nas
                    // margens abaixo), senão a borda dela seria cortada reta.
                    setPaddingRelative(sobra, sobra, sobra, sobra)
                    if ("nomes_camada" !in HomeDrawDebug.desligadas) setLayerType(View.LAYER_TYPE_HARDWARE, null)
                }
                // Centro do nome = centro do ícone i (o passo do trilho é TRILHO_ICONE + TRILHO_VAO); a altura é a da fonte.
                val fm = t.paint.fontMetricsInt
                val topo = dp(i * (TRILHO_ICONE + TRILHO_VAO) + TRILHO_ICONE / 2f) - (fm.descent - fm.ascent) / 2f
                nomesTrilho.addView(t, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = kotlin.math.round(topo).toInt() - sobra; marginStart = -sobra })
                maior = maxOf(maior, t.paint.measureText(k.nome) / dm.density)
            }
            larguraNomes = maior.coerceAtMost(NOME_TRILHO_MAX)
        }
        val comNomes = cats.size > 1 && "nomes_trilho" !in HomeDrawDebug.desligadas
        nomesTrilho.visibility = if (comNomes) View.VISIBLE else View.GONE
        margem = if (comNomes) maxOf(StripHome.MARGEM, StripHome.TRILHO_X + 2f - TRILHO_ICONE / 2f + NOME_TRILHO_X + larguraNomes + NOME_TRILHO_FOLGA)
            else StripHome.MARGEM
        // O mundo escolhido SAI do trilho (Paulo, 25/11/2026: o ícone ficava duplicado, no trilho e grande na linha):
        // no trilho fica o vão dele, e o ícone grande da linha "voa" desse vão para o lugar dele (zoom para a direita).
        // O que deixou de ser o escolhido volta voando para o vão dele.
        val voo = dp((StripHome.TRILHO_X + 2f) - (margem + StripHome.ICONE / 2f))   // do lugar grande até o vão (negativo)
        val zoom = StripHome.ICONE / TRILHO_ICONE
        val antigo = mundoDesenhado
        for (i in 0 until trilho.childCount) trilho.getChildAt(i).let { v ->
            val atual = i == cat
            v.animate().cancel()
            if (atual) { v.alpha = 0f; v.translationX = 0f; v.scaleX = TRILHO_OUTROS; v.scaleY = TRILHO_OUTROS; return@let }
            if (anima && i == antigo && antigo != cat) {
                // volta do lugar grande para o vão, encolhendo
                v.translationX = -voo; v.scaleX = zoom; v.scaleY = zoom; v.alpha = 1f
                v.animate().translationX(0f).scaleX(TRILHO_OUTROS).scaleY(TRILHO_OUTROS).alpha(0.38f)
                    .setDuration(StripHome.MS_VOO).setInterpolator(curvaVoo).start()
            } else { v.translationX = 0f; v.scaleX = TRILHO_OUTROS; v.scaleY = TRILHO_OUTROS; v.alpha = 0.38f }
        }
        // O nome do escolhido some junto com o ícone dele (o nome grande está na linha); o do que deixou de ser volta no tempo do voo.
        for (i in 0 until nomesTrilho.childCount) nomesTrilho.getChildAt(i).let { v ->
            val alvo = if (i == cat) 0f else NOME_TRILHO_ALFA
            v.animate().cancel()
            if (anima && antigo >= 0 && antigo != cat && (i == antigo || i == cat)) v.animate().alpha(alvo).setDuration(StripHome.MS_VOO).setInterpolator(curvaVoo).start()
            else v.alpha = alvo
        }
        // Cards grandes (ou com placa, ou a grade de 2 linhas) não encostam no pé da tela nem na linha do mundo: sobem o que
        // precisar. [topo] = alto do bloco de cards (o card em foco sobe mais 4 dp).
        val folgaPlaca = if (o.glass) StripHome.PLACA else 0f
        // O zoom do foco (30% na pele do Projectivy) cresce para baixo também: a folga do pé conta com ele.
        val folgaZoom = o.cardH * (o.zoomFoco - 1f) / 2f
        val topo = minOf(altura() - StripHome.CARDS_DO_FUNDO - o.cardH / 2f, altura() - 16f - folgaPlaca - folgaZoom - o.blocoH)
        val topoLinha = minOf(altura() - StripHome.LINHA_DO_FUNDO, topo - folgaPlaca - StripHome.SUBIR_FOCO - 14f - StripHome.LINHA_A)
        if (height > 0 && altura() - topoLinha != baseAvisada) { baseAvisada = altura() - topoLinha; aoMudarBase?.invoke(baseAvisada) }
        // o trilho anda para que o vão do mundo escolhido fique sempre na altura da linha do mundo (sobe e desce nas setas)
        // Em pixel inteiro: a camada do nome parada entre dois pixels sairia borrada.
        val trilhoY = kotlin.math.round(dp(topoLinha + StripHome.LINHA_A / 2f - (cat * (TRILHO_ICONE + TRILHO_VAO) + TRILHO_ICONE / 2f)))
        faixa.translationX = kotlin.math.round(dp(StripHome.TRILHO_X + 2f - TRILHO_ICONE / 2f))
        faixa.animate().cancel()
        if (anima && antigo >= 0 && antigo != cat) faixa.animate().translationY(trilhoY).setDuration(StripHome.MS_VOO).setInterpolator(curvaVoo).start()
        else faixa.translationY = trilhoY
        faixa.visibility = if (cats.size > 1) View.VISIBLE else View.INVISIBLE
        linha.translationX = dp(margem)

        // linha do mundo
        val ids = c.itens.map { it.id }
        val mundoNovo = cat != mundoDesenhado || ids != idsDesenhados
        val trocouMundo = cat != mundoDesenhado
        val trocouAnim = (icone.drawable as? WorldMotion)?.let { it.anim != o.worldAnim } ?: false
        if (trocouMundo || trocouAnim) {
            // Ícone vivo (24/11/2026; estilos de 25/11 no Ajuste fino): anima sem parar; sem movimento permitido, o parado.
            (icone.drawable as? WorldMotion)?.stop()
            icone.setImageDrawable(if (WorldMotion.permitido(context) && "icones_parados" !in HomeDrawDebug.reducoes) WorldMotion(c.cat, DesignTokens.CREAM, anim = o.worldAnim).also { if (isShown && naFrente()) it.start() }
                else WorldGlyph(c.cat, DesignTokens.CREAM))
            nome.text = c.nome
        }
        escreverDesc(c)
        if (trocouMundo && anima && antigo >= 0) {
            // o ícone sai do vão do trilho (mesma altura) e cresce até o lugar dele; os textos entram logo atrás
            // Lição da Sofy (#926/#982): os quadros desta troca contam à parte (voo + escada dos cards + folga).
            br.paulo.tvlauncher.observer.DesempenhoTv.trocouMundo(maxOf(StripHome.MS_VOO, StripHome.MS_TEXTO, StripHome.MS_CARDS + StripHome.ESCALONA_MS * 8) + 100)
            linha.animate().cancel(); linha.alpha = 1f; linha.translationY = dp(topoLinha)
            icone.animate().cancel()
            icone.translationX = voo; icone.scaleX = 1f / zoom; icone.scaleY = 1f / zoom
            icone.animate().translationX(0f).scaleX(1f).scaleY(1f).setDuration(StripHome.MS_VOO).setInterpolator(curvaVoo).start()
            for (t in listOf(nome, barrinha, desc)) {
                t.animate().cancel(); t.alpha = 0f; t.translationY = dp(6f * direcao)
                t.animate().alpha(1f).translationY(0f).setStartDelay(StripHome.MS_TEXTO / 2).setDuration(StripHome.MS_TEXTO / 2 + 80).setInterpolator(curvaVoo)
                    .apply { if (t !== barrinha && "texto_camada" in HomeDrawDebug.reducoes) withLayer() }   // ver HomeDrawDebug.REDUCOES
                    .withEndAction { t.animate().setStartDelay(0) }.start()
            }
        } else if (!linhaAnimando) {
            linha.alpha = 1f; linha.translationY = dp(topoLinha)
            if (trocouMundo) { icone.animate().cancel(); icone.translationX = 0f; icone.scaleX = 1f; icone.scaleY = 1f
                for (t in listOf(nome, barrinha, desc)) { t.animate().cancel(); t.alpha = 1f; t.translationY = 0f } }
        }

        // cards
        val fmt = o.format
        val grade = fmt.grade
        // O tema do sistema também refaz os cards: trocado em Ajustes, vale na volta para a home (o tema vale em TODO o sistema).
        val look = br.paulo.tvlauncher.settings.SystemLook.atual
        if (mundoNovo || o != opcoesDesenhadas || look != lookDesenhado) { refazerCards(c, o, look); opcoesDesenhadas = o; lookDesenhado = look }
        else acompanhar(c, o)
        // Trilha (#714, 30/11/2026): o mundo na tela entra no contexto do SLOW_HOME e no arquivo de queda.
        if (mundoNovo) br.paulo.tvlauncher.observer.ScreenTrail.marcar("mundo_" + c.cat.id, "Home")
        mundoDesenhado = cat; idsDesenhados = ids; formatoDesenhado = fmt
        val s = sel.coerceIn(0, (cards.size - 1).coerceAtLeast(0))
        val sCol = StripHome.coluna(s, grade)
        val nCols = StripHome.colunas(cards.size, grade)
        // largura de cada COLUNA (na fileira comum, coluna = card)
        val larguras = (0 until nCols).map { col -> if (grade) o.cardW else larguraCard(cards[col], col == s && o.name && fmt.nomeNoFoco, o) }
        val vao = o.vao
        val semMenu = naFrente()
        // O card em foco cresce (zoom das Fileiras) e abre espaço: os vizinhos se afastam metade do que ele cresceu.
        val zoomCard = if (focada && semMenu && fmt != StripHome.Format.ONLY && !grade) o.zoomFoco else 1f
        val abre = larguras.getOrElse(sCol) { o.cardW } * (zoomCard - 1f) / 2f
        val (ini, vis) = StripHome.janela(sCol, larguras, vao, largura() - margem - StripHome.MARGEM - 2 * abre)
        // x de cada coluna: a 1ª visível começa na margem; as de antes ficam à esquerda, fora (a linha desliza)
        val xs = FloatArray(nCols)
        // O crescido fica centrado no lugar dele + metade do que cresceu; os de depois andam o crescimento inteiro (Sala, 29/11:
        // com tudo deslocado, o vão depois do foco dobrava e o de antes sumia, encostando no vizinho).
        var x = margem
        for (i in ini until nCols) { xs[i] = x + (if (i == sCol) abre else if (i > sCol) 2 * abre else 0f); x += larguras[i] + vao }
        x = margem
        for (i in ini - 1 downTo 0) { x -= larguras[i] + vao; xs[i] = x }
        fun yDe(i: Int) = topo + StripHome.linhaDaGrade(i, grade) * (o.cardH + StripHome.VAO_GRADE)
        for ((i, k) in cards.withIndex()) {
            val col = StripHome.coluna(i, grade)
            val escolhido = i == s
            val visivel = col - ini in 0 until vis
            val w = larguras[col]
            val lp = k.raiz.layoutParams
            if (lp.width != dpi(w)) { lp.width = dpi(w); k.raiz.layoutParams = lp }
            k.nomeFoco.visibility = if (escolhido && o.name && fmt.nomeNoFoco) View.VISIBLE else View.GONE
            val cresce = if (escolhido) zoomCard else 1f
            val escala = (if (fmt == StripHome.Format.ONLY) soEscolhido(k, escolhido) else 1f) * cresce
            k.escala = escala
            tingir(k, escolhido, focada)
            moverIconeDoCard(k, escolhido, focada && semMenu && visivel, kotlin.math.abs(col - sCol), o)
            camadaDoCard(k, escolhido && focada)
            val sobe = if (escolhido && focada) StripHome.SUBIR_FOCO else 0f
            val ty = dp(yDe(i) - sobe)
            val alfa = if (visivel) 1f else 0f
            k.raiz.elevation = dp(if (escolhido && focada) 10f else 4f)
            // nome embaixo do redondo: acompanha o card; o do escolhido fica creme cheio
            val fx = dp(xs[col] - NOME_FORA_SOBRA / 2f); val fy = dp(yDe(i) + o.cardH + 6f)
            k.fora?.setTextColor(if (escolhido && focada) DesignTokens.CREAM else desc2)
            if (anima && !mundoNovo) {
                k.raiz.animate().cancel()
                k.raiz.animate().translationX(dp(xs[col])).translationY(ty).alpha(alfa).scaleX(escala).scaleY(escala).setDuration(StripHome.MS).setInterpolator(curva).start()
                k.fora?.animate()?.translationX(fx)?.translationY(fy)?.alpha(alfa)?.setDuration(StripHome.MS)?.setInterpolator(curva)?.start()
            } else if (!(anima && mundoNovo)) {
                k.raiz.animate().cancel()
                k.raiz.translationX = dp(xs[col]); k.raiz.translationY = ty; k.raiz.alpha = alfa; k.raiz.scaleX = escala; k.raiz.scaleY = escala
                k.fora?.apply { animate().cancel(); translationX = fx; translationY = fy; alpha = alfa }
            } else {
                // mundo novo: os cards entram de baixo, coluna depois de coluna (40 ms)
                k.raiz.animate().cancel()
                k.raiz.translationX = dp(xs[col]); k.raiz.translationY = ty + dp(10f); k.raiz.alpha = 0f; k.raiz.scaleX = escala; k.raiz.scaleY = escala
                k.fora?.apply { animate().cancel(); translationX = fx; translationY = fy + dp(10f); alpha = 0f }
                val atraso = StripHome.ESCALONA_MS * (col - ini)
                if (visivel) {
                    k.raiz.animate().translationY(ty).alpha(1f).setStartDelay(atraso)
                        .setDuration(StripHome.MS_CARDS).setInterpolator(curva).withEndAction { k.raiz.animate().setStartDelay(0) }.start()   // cards a 420 ms, sem escada, curva antiga (A/B na Sala, 02/12: 2,9% de quadros lentos contra 3,0%)
                    k.fora?.let { f -> f.animate().translationY(fy).alpha(1f).setStartDelay(atraso).setDuration(StripHome.MS_CARDS).setInterpolator(curva)
                        .withEndAction { f.animate().setStartDelay(0) }.start() }
                } else k.raiz.translationY = ty
            }
            if (col - ini in -1..vis) pedirBanner(k, o)
        }
        // Foco (pele das Fileiras, 28/11/2026): borda creme por cima do card em foco, que sobe 4 dp e cresce como nas Fileiras; antes era
        // um anel laranja em volta (laranja fica só para marca e progresso). Só com o foco na linha e nenhuma janela por cima.
        cards.getOrNull(s)?.let { _ ->
            val ligado = if (focada && semMenu) 1f else 0f
            val kf = if (ligado > 0f) zoomCard else 1f
            val cw = larguras[sCol]; val ch = o.cardH
            (anel.background as? GradientDrawable ?: GradientDrawable().also { anel.background = it }).apply {
                cornerRadius = dp(o.raio * kf); setColor(0); setStroke(dpi(FOCO_BORDA), DesignTokens.CREAM)
            }
            val lp = anel.layoutParams
            val aw = dpi(cw * kf); val ah = dpi(ch * kf)
            if (lp.width != aw || lp.height != ah) { lp.width = aw; lp.height = ah; anel.layoutParams = lp }
            val ax = dp(xs[sCol] - cw * (kf - 1f) / 2f); val ay = dp(yDe(s) - StripHome.SUBIR_FOCO - ch * (kf - 1f) / 2f)
            anel.animate().cancel()
            if (anima && !mundoNovo) anel.animate().translationX(ax).translationY(ay).alpha(ligado).setDuration(StripHome.MS).setInterpolator(curva).start()
            else { anel.translationX = ax; anel.translationY = ay; anel.alpha = if (anima && mundoNovo) 0f else ligado
                if (anima && mundoNovo && ligado > 0f) anel.animate().alpha(1f).setStartDelay(StripHome.ESCALONA_MS * (sCol - ini)).setDuration(StripHome.MS_CARDS)
                    .withEndAction { anel.animate().setStartDelay(0) }.start() }
        }
        // placa de vidro atrás dos visíveis
        if (o.glass && vis > 0) {
            val p = StripHome.PLACA
            var total = 0f
            for (i in ini until ini + vis) total += larguras[i] + (if (i > ini) vao else 0f)
            val lp = placa.layoutParams
            val pw = dpi(total + 2 * p); val ph = dpi(o.blocoH + 2 * p)
            if (lp.width != pw || lp.height != ph) { lp.width = pw; lp.height = ph; placa.layoutParams = lp }
            (placa.background as GradientDrawable).cornerRadius = dp(o.corners.dp + p)
            placa.translationX = dp(margem - p); placa.translationY = dp(topo - p)
            placa.visibility = View.VISIBLE
        } else placa.visibility = View.GONE
    }

    /** O jeito de cards do mundo [cat] (o dele, se tiver; senão o do Ajuste fino). A [HomeCruz] usa para as teclas da grade. */
    fun formato(cat: CruzLogica.Categoria): StripHome.Format = opcoesDe(cat).format

    private fun opcoesDe(cat: CruzLogica.Categoria) = StripHome.doMundo(opcoes, WorldOptions.of(context, cat).cards)

    // A aparência de cada card (placa, borda, tinta e animação do ícone) fica em StripCardLook.kt.

    /** O texto do mundo mudou (o que tem agora); a linha fica onde está. */
    fun atualizarTexto(cats: List<HomeCruz.Categoria>, cat: Int) {
        val c = cats.getOrNull(cat) ?: return
        // O próximo redesenho sozinho (volta à tela, mudança de tamanho) parte destes itens, não dos de antes.
        if (ultimo != null) ultimo = { mostrar(cats, cat, selDesc, focadaDesc, false, 0) }
        escreverDesc(c)
        val o = opcoesDesenhadas
        if (o != null && catDosCards == c.cat && acompanhar(c, o)) ultimo?.invoke()
    }

    /** A barra de progresso do card: pílula recuada no pé, trilho cinza claro com a parte vista em laranja. */
    internal fun porBarra(raiz: FrameLayout, item: HomeCruz.Item, o: StripHome.Options) {
        val larg = o.cardW - 2 * PROGRESSO_RECUO
        val pista = FrameLayout(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS   // entra no card depois dele (onViewAdded)
            background = Estilo.fundo(context, Estilo.alfa(DesignTokens.TEXT_SECONDARY, TRILHO_ALFA), (PROGRESSO_A / 2).toInt())
            clipToOutline = true
        }
        val cheio = View(context).apply { setBackgroundColor(Estilo.ACENTO); pivotX = 0f; scaleX = fracaoDaBarra(item.progresso) ?: 0f }
        pista.addView(cheio, LayoutParams(dpi(larg), LayoutParams.MATCH_PARENT))
        pista.visibility = if (fracaoDaBarra(item.progresso) == null) View.GONE else View.VISIBLE
        raiz.addView(pista, LayoutParams(dpi(larg), dpi(PROGRESSO_A), Gravity.BOTTOM or Gravity.START).apply {
            marginStart = dpi(PROGRESSO_RECUO); bottomMargin = dpi(PROGRESSO_RECUO) })
        barras[item.id] = cheio
    }

    /** O progresso que vira barra: entre 1% e 99,5% (fora disso não há "onde parou" para mostrar). */
    internal fun fracaoDaBarra(p: Float?): Float? = ProgressRules.shown(p)

    /** id do item -> o preenchimento laranja da barra dele (o pai é o trilho), para a barra andar sem refazer o card. */
    internal var barras = HashMap<String, View>()

    // O card em foco: a descrição fala dele (Paulo, 24/11/2026: "o que aparece deveria ser relacionado a cada card").
    internal var selDesc = 0
    internal var focadaDesc = false

    // ------------------------------------------------------------------ o estado que anda (no lugar do "…")
    // Escrever e andar a descrição ficam em StripDescription.kt.

    internal var rolagem: android.animation.ValueAnimator? = null
    internal val tarefaRolar = Runnable { andarTexto() }
    internal val tarefaVoltar = Runnable {
        desc.animate().alpha(0f).setDuration(ROLA_SOME / 2).withEndAction {
            desc.scrollTo(0, 0)
            desc.animate().alpha(1f).setDuration(ROLA_SOME / 2).withEndAction { postDelayed(tarefaRolar, ROLA_PAUSA) }.start()
        }.start()
    }

    /** "Não deu para abrir": vira a descrição por uns segundos (o leitor de tela fala pela HomeCruz). */
    fun aviso(texto: String, ms: Long) {
        avisoAte = System.currentTimeMillis() + ms
        pararRolagem()
        desc.text = texto
        desc.setTextColor(Estilo.ACENTO)
        barrinha.visibility = View.VISIBLE
        removeCallbacks(fimDoAviso)   // um aviso novo não termina na hora do antigo
        postDelayed(fimDoAviso, ms)
    }

    /** O card escolhido "aperta" e volta: o OK foi entendido. */
    fun apertar(sel: Int) {
        val card = cards.getOrNull(sel) ?: return
        if (semAnimacao()) return
        // Volta ao tamanho de antes: em foco o card é maior que 1, e voltando a 1 ele ficava pequeno dentro da borda do foco até
        // a tecla seguinte (app que não abre, rádio que toca sem sair da HOME). Só a escala muda aqui: um OK no meio de um
        // passo não pode parar o card no caminho (cancelar tudo parava).
        val k = card.raiz; val cheio = card.escala
        k.pivotX = k.width / 2f; k.pivotY = k.height / 2f
        k.animate().scaleX(cheio * 0.94f).scaleY(cheio * 0.94f).setStartDelay(0).setDuration(br.paulo.tvlauncher.DesignTokens.MS_MICRO).withEndAction {
            k.animate().scaleX(cheio).scaleY(cheio).setDuration(br.paulo.tvlauncher.DesignTokens.MS_FAST).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
        }.start()
    }

    // ------------------------------------------------------------------ cards

    private fun larguraCard(k: Card, comNome: Boolean, o: StripHome.Options): Float {
        if (!comNome) return o.cardW
        val folga = if (o.format == StripHome.Format.WIDE) 16f else 12f
        return o.cardW + k.nomeFoco.paint.measureText(k.item.nome) / dm.density + folga
    }

    /** [a] misturada em [b]: [quantoB] = 0 só a, 1 só b. */
    internal fun mistura(a: Int, b: Int, quantoB: Float): Int {
        fun c(s: Int) = (((a shr s) and 0xFF) * (1 - quantoB) + ((b shr s) and 0xFF) * quantoB).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (c(16) shl 16) or (c(8) shl 8) or c(0)
    }

    internal fun semAnimacao() = runCatching {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)

    /** Para o teste de tela. */
    fun linhaDoMundo(): View = linha
    fun descricao(): TextView = desc
    fun cardsVisiveis(): List<View> = cards.map { it.raiz }.filter { it.alpha > 0.5f }
}
