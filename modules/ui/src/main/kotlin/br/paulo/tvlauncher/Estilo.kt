package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.home.FundoEscuroPronto
import br.paulo.tvlauncher.home.CrossLook
import br.paulo.tvlauncher.home.IconeApp
import br.paulo.tvlauncher.home.IconeLinha
import br.paulo.tvlauncher.home.SonsCruz
import br.paulo.tvlauncher.home.World
import br.paulo.tvlauncher.player.JanelaIcones
import br.paulo.tvlauncher.settings.Fontes

/**
 * O sistema de design do launcher (10/11/2026, dono: "todo o launcher precisa ser conciso e coerente").
 * Proposta aprovada: https://claude.ai/artifact/3a6coAJtQT1s9E37Gb3JVw
 *
 * Regra de uso: tela nova (ou tela mexida) NÃO escreve cor, tamanho de letra, raio nem tempo de animação na mão.
 * Pede aqui: `Estilo.texto(ctx, Papel.TITULO, "Configurações")`, `Estilo.linhaOpcao(...)`, `Estilo.pilula(...)` etc.
 * Assim, mudar o visual do app inteiro é mudar este arquivo.
 *
 * Medidas em dp/sp da TV: a Sala tem 1920x1080 px com densidade 320, ou seja, 960 x 540 dp.
 */
object Estilo {

    // ------------------------------------------------------------------ cores
    /**
     * Alto contraste (elevação 16.3, 17/11/2026): texto secundário, bordas, acento e erro sobem para pelo menos 7:1
     * (WCAG AAA) sobre o fundo. Ligado em Configurações; vale para a tela aberta depois de ligar (as abertas redesenham
     * ao voltar). Lido de Extras.Chave.ALTO_CONTRASTE pelo [LauncherApp] e ao trocar a chave.
     */
    @Volatile var altoContraste = false

    // Formato 0xAARRGGBB: os dois primeiros dígitos são a opacidade (FF = sólido, 00 = invisível).

    /** Fundo de toda tela sem imagem atrás (era o fundo mais usado no código antigo). */
    const val FUNDO = DesignTokens.NIGHT
    /** Superfície de card/linha em tela lisa: branco a 6%. */
    const val SUPERFICIE = 0x0FFFFFFF
    /** Superfície um nível acima (linha focada sem virar pílula, chip ativo): branco a 12%. */
    const val SUPERFICIE_ALTA = 0x1FFFFFFF
    /** Fio de borda das superfícies: branco a 8%. */
    val BORDA: Int get() = if (altoContraste) 0x8CFFFFFF.toInt() else 0x14FFFFFF
    /** Vidro (sobre imagem): tinta escura translúcida + fio claro. Igual à pílula da HOME que o dono aprovou. */
    const val VIDRO_TINTA = 0x8C121212.toInt()
    const val VIDRO_BORDA = 0x38FFFFFF

    /** Texto: principal, explicação (70%) e rótulo apagado (48%). Nunca branco puro em bloco grande: cansa a vista. */
    const val TEXTO = DesignTokens.CREAM
    val TEXTO_2: Int get() = if (altoContraste) 0xFFFFF3E6.toInt() else 0xB3FFF3E6.toInt()
    // era 0x7A (4,4:1, pente fino 19/11/2026), depois 0x86; a auditoria com dados (02/12/2026) achou 4,0-4,3:1 sobre os
    // cartões das Configurações e da Previsão em cima da foto: 0x98 dá ≥ 4,7:1 nesses fundos e segue abaixo do TEXTO_2 (0xB3).
    val TEXTO_3: Int get() = if (altoContraste) 0xD9FFF3E6.toInt() else 0x98FFF3E6.toInt()
    /**
     * Texto em cima do foco. Só o Quadro (foco branco) escurece o texto; no Fio e no Véu o fundo continua escuro,
     * então o texto focado fica creme (régua de estilo, 22/11/2026: no painel rápido ele sumia, escuro sobre escuro).
     */
    private val focoBranco: Boolean get() = br.paulo.tvlauncher.settings.FocusStyle.atual == br.paulo.tvlauncher.settings.FocusStyle.BOX
    val TEXTO_NO_FOCO: Int get() = if (focoBranco) DesignTokens.NIGHT else TEXTO
    /**
     * Texto em cima de um fundo SEMPRE branco ([FOCO]: pílula do alarme, anéis do painel rápido, ações da ficha), em
     * qualquer estilo de foco. O [TEXTO_NO_FOCO] é creme no Fio e no Véu: em cima do branco o botão ficava vazio
     * (teste 100%, Sala, 23/11/2026: "Parar" do timer e ações da ficha invisíveis).
     */
    const val TEXTO_SOBRE_FOCO = DesignTokens.NIGHT
    const val TEXTO_SOBRE_FOCO_2 = 0xA6121212.toInt()
    val TEXTO_NO_FOCO_2: Int get() = if (!focoBranco) TEXTO_2 else if (altoContraste) DesignTokens.NIGHT else 0xA6121212.toInt()

    /** O ÚNICO acento: "ligado", valor escolhido, progresso. Foco NÃO usa acento: foco é branco. */
    val ACENTO: Int get() = if (altoContraste) acentoAlto else acentoBase
    /** Acento legível sobre o foco branco. */
    // No vidro fosco (Véu) o laranja sobre o vidro claro dava 3,8:1 (AuditoriaTelasTest, Placar "✓ on target", 01/12/2026):
    // o texto em destaque fica creme como o resto, e o ✓ continua dizendo que está escolhido.
    val ACENTO_NO_FOCO: Int get() = if (br.paulo.tvlauncher.settings.FocusStyle.atual == br.paulo.tvlauncher.settings.FocusStyle.VEIL) TEXTO
        else if (!focoBranco) ACENTO else if (altoContraste && acentoBase == DesignTokens.ORANGE) 0xFF8A2900.toInt() else acentoNoFocoBase
    /** A cor de destaque escolhida no Ajuste fino (CardStyle.aplicar); laranja da marca de fábrica. */
    @Volatile var acentoBase = DesignTokens.ORANGE
    @Volatile var acentoAlto = DesignTokens.ORANGE_HIGH
    @Volatile var acentoNoFocoBase = DesignTokens.ORANGE_ON_LIGHT
    /** Semânticas: atenção (chuva, vencimento) e erro/ao vivo. Não contam como acento. */
    const val ATENCAO = DesignTokens.ATTENTION
    val ERRO: Int get() = if (altoContraste) 0xFFFFA08C.toInt() else DesignTokens.ERROR
    /** Foco: branco. A TV é vista a 3 m; o foco tem que ser a coisa mais óbvia da tela. */
    const val FOCO = DesignTokens.FOCUS

    // ------------------------------------------------------------------ tipografia (5 papéis, Nunito)

    /** Papel do texto: tamanho em sp, peso pedido (escala antiga 400-600; [Fontes.nunito] sobe um degrau) e cor. Caixa alta + espaçamento só na SECAO. */
    enum class Papel(val sp: Float, val peso: Int, private val nivel: Int, val caixaAlta: Boolean = false, val espaco: Float = 0f) {
        /** Hora, temperatura grande. */
        DISPLAY(56f, 200, 1),      // régua 22/11/2026: número fino (era 800)
        /** Título de tela, nome do item em destaque. */
        TITULO(32f, 300, 1),       // era 28, depois 30·600 (régua 22/11/2026: leve, sem negrito)
        /** Linhas, cards, botões. */
        CORPO(20f, 400, 1),        // era 16, depois 18·500 (régua 22/11/2026: 20 sp regular)
        /** Explicação, metadado. */
        LEGENDA(18f, 400, 2),      // era 13, 15, 17 (régua 22/11/2026: nada na TV abaixo de 18 sp)
        /** Nome de grupo ("PRÓXIMOS 9 DIAS"). */
        SECAO(18f, 400, 3);   // era 13·caixa alta, depois 15 (régua 22/11/2026: sem maiúsculas; o grupo se separa por tamanho e cor)

        /** A cor do papel na hora (o alto contraste, 16.3, muda TEXTO_2 e TEXTO_3). */
        val cor: Int get() = when (nivel) { 1 -> TEXTO; 2 -> TEXTO_2; else -> TEXTO_3 }
    }

    fun fonte(peso: Int): Typeface = Fontes.nunito(peso)

    /**
     * Filmes, Séries e TV ao vivo (13/11/2026: letra maior para ler a 3 m). São telas de LER, a 3 m do sofá, então
     * ficam um degrau acima de [Papel.CORPO]/[Papel.LEGENDA]: ~+15% nos títulos e +20-30% no texto corrido e nas listas.
     * As três telas usam estes mesmos números para continuarem iguais entre si.
     */
    object Leitura {
        // Ficha de filme/série
        const val TITULO = 32f          // era 28 (filme) / 26 (série)
        const val DADOS = 18f           // régua 22/11: mín. 18 (era 17); ano · duração · nota · gênero; era 14 / 13,5
        const val SINOPSE = 18f         // era 15 / 13,5
        const val CREDITOS = 18f        // régua 22/11: mín. 18 (era 16); Direção, Elenco; era 13
        const val AVISO = 18f           // régua 22/11: mín. 18 (era 15); "carregando…", "sem episódios"; era 13 / 14
        const val BOTAO = 18f           // Assistir, Trailer…; era 16
        const val BOTAO_PEQUENO = 18f   // régua 22/11: mín. 18 (era 16); temporadas; era 13,5
        // Linhas de lista: episódio, canal
        const val ITEM = 18f            // régua 22/11: mín. 18 (era 17); número e nome; era 14 / 14,5
        const val ITEM_DETALHE = 18f    // régua 22/11: mín. 18 (era 15); sinopse do episódio, programa do canal; era 12
        // Coluna de categorias e cabeçalhos
        const val CATEGORIA = 18f       // régua 22/11: mín. 18 (era 16); era 14,5
        const val CONTAGEM = 18f        // régua 22/11: mín. 18 (era 15); número ao lado da categoria; era 13,5 (19/11/2026: mínimo 15)
        const val ROTULO = 18f          // régua 22/11: mín. 18 (era 15); "CATEGORIAS", "A SEGUIR"; era 13 (19/11/2026: mínimo 15)
        const val DICA = 18f            // régua 22/11: mín. 18 (era 15); linha de teclas no rodapé; era 12,5 (19/11/2026: mínimo 15)
        // Grade de pôsteres e painel do canal
        const val CARD = 18f            // régua 22/11: mín. 18 (era 15); nome embaixo do pôster; era 14,5 (19/11/2026: mínimo 15)
        // Pergunta grande do "Cuidar de longe" (15/11/2026): para quem lê com dificuldade, de longe, às vezes com pressa.
        const val PERGUNTA = 40f        // "Mandar pedido de ajuda para Ana?"
        const val PERGUNTA_TEXTO = 24f  // a explicação embaixo
        const val PERGUNTA_BOTAO = 26f  // Mandar / Desistir, Feito / Depois
        const val PERGUNTA_MENOR = 32f  // pergunta com lista embaixo (consentimento): ainda o TITULO da ficha
        const val PERGUNTA_ITEM = 20f   // itens da lista do consentimento
        const val COLUNA_CATEGORIAS = 230   // largura (dp) da coluna esquerda do player (14/11/2026; era 210)
        const val GRADE_COLUNAS = 5     // pôsteres por linha em Filmes e Séries; eram 6 (pôster ~20% maior)
        const val POSTER_ALTURA = 180   // dp; era 150 (mantém a proporção 2:3 com 5 colunas)
        const val FOCADO = 18f          // régua 22/11: mín. 18 (era 16); linha do item em foco acima da grade; era 14
        const val PROGRAMA = 22f        // título do programa no detalhe do canal; era 19
    }

    // ------------------------------------------------------------------ forma, espaço, movimento

    /** Só 3 raios: chip pequeno, card/painel e pílula (botão, foco de lista, avisos). */
    /** Cantos do Ajuste fino (CardStyle.Corners): multiplica os raios abaixo. A pílula continua pílula. */
    @Volatile var escalaRaio = 1f
    val RAIO_PEQUENO: Int get() = br.paulo.tvlauncher.settings.CardStyle.raio(DesignTokens.RADIUS_SMALL, escalaRaio)
    // Os cantos do cartão vêm do tema do sistema (SystemLook, 28/11/2026); antes DesignTokens.RADIUS_MEDIUM.
    val RAIO: Int get() = br.paulo.tvlauncher.settings.CardStyle.raio(br.paulo.tvlauncher.settings.SystemLook.atual.raio, escalaRaio)
    const val RAIO_PILULA = DesignTokens.RADIUS_PILL

    /** Grade de 8 dp. */
    const val E1 = 8
    const val E2 = 16
    const val E3 = 24
    const val E6 = 48
    /** Margem segura da TV (algumas cortam a borda da imagem). */
    const val MARGEM_LATERAL = 48
    const val MARGEM_VERTICAL = 27

    /** Só 2 tempos, os mesmos do painel e do celular (design/tokens.json, escala do transitions.dev): foco 150 ms (o controle
     *  tem que parecer instantâneo) e entrar/sair 250 ms, sempre com a curva smooth-out (começa rápido, pousa macio). */
    const val FOCO_MS = DesignTokens.MS_QUICK
    const val TRANSICAO_MS = DesignTokens.MS_FAST
    internal val desacelera = DesignTokens.EASE_OUT.let { PathInterpolator(it[0], it[1], it[2], it[3]) }
    /** A curva única do padrão (design/tokens.json motion.easeOut): todo abrir, fechar e deslizar. Nova a cada chamada (ValueAnimator guarda estado). */
    fun curva(): android.view.animation.Interpolator = DesignTokens.EASE_OUT.let { PathInterpolator(it[0], it[1], it[2], it[3]) }

    /** Quanto cresce o que ganha foco: card 8%, linha de lista 2%. */
    const val ESCALA_CARD = 1.05f   // era 1,08 (régua 22/11/2026: nada "pula" na tela)
    const val ESCALA_LINHA = 1f      // era 1,02: linha de lista não cresce; o foco basta

    /**
     * Vidro fosco do foco [FocusStyle.VEIL]: branco a 16% com fio creme de 2 dp a 70%. O texto continua claro.
     * Porquê (Paulo, 01/12/2026: "pq não vidro fosco no clima? agride menos os olhos durante a noite"): a placa branca
     * cheia do Quadro ofuscava no escuro. Era branco a 10% com fio branco a 38% e 1 dp, fraco demais para ler a 3 m.
     */
    const val VEU_TINTA = 0x29FFFFFF
    const val VEU_BORDA = 0xB3FFF3E6.toInt()
    const val VEU_BORDA_DP = 2
    /** Anel do foco [FocusStyle.RING]: 3 dp de anel. */
    const val ANEL_DP = 3
    /** Fio que separa as opções de uma lista (régua: separar por fio, não por caixa): branco a 12%. */
    const val FIO = 0x1FFFFFFF

    /**
     * O jeito de foco escolhido (Ajuste fino > Foco). Lido a cada mudança de foco: trocar vale na hora. O perfil ativo
     * vem da memória ([br.paulo.tvlauncher.settings.FocusStyle.lerNoFoco]): o arquivo dele não é aberto a cada tecla.
     */
    fun focoAtual(ctx: Context): br.paulo.tvlauncher.settings.FocusStyle = br.paulo.tvlauncher.settings.FocusStyle.lerNoFoco(ctx)

    /**
     * O traço do foco [FocusStyle.LINE] (Paulo, 22/11/2026): laranja, VERTICAL (horizontal parecia barra de progresso),
     * curto (30% da altura, entre 10 e 14 dp; 22/11 00:30 "um tiquinho menor e mais gordinho": 4 dp de largura) e de pontas redondas, encostado à esquerda do item.
     */
    fun traco(ctx: Context, cor: Int = ACENTO): Drawable = StyleFocus.traco(ctx, cor)

    /** Fio de 1 dp embaixo da linha de lista, com recuo dos lados (régua: opção sem caixa, separada por fio). */
    fun fioBaixo(ctx: Context): Drawable = StyleFocus.fioBaixo(ctx)

    /**
     * O fundo de um item focado, no jeito escolhido. [base] = o fundo que o item tem sem foco (no Fio ele fica, com o
     * traço por cima; no Véu e no Quadro o foco o substitui).
     */
    fun fundoFocado(ctx: Context, raioDp: Int, base: Drawable? = null): Drawable = StyleFocus.fundoFocado(ctx, raioDp, base)

    /**
     * A cor do ícone de linha no item em foco: laranja no padrão das Fileiras (Paulo, 26/11/2026) e no Fio, senão a do
     * texto. No Fio (tema Aconchego) o traço de 4 dp sozinho sumia nas asas da barra única, onde o item é só um ícone
     * (pente fino na Sala, v480666, 30/11/2026): o ícone laranja é o que diz onde está o foco.
     */
    fun corIconeNoFoco(ctx: Context): Int = when (focoAtual(ctx)) {
        br.paulo.tvlauncher.settings.FocusStyle.RING, br.paulo.tvlauncher.settings.FocusStyle.LINE -> ACENTO
        else -> if (focoEscurece(ctx)) TEXTO_NO_FOCO else TEXTO
    }

    /**
     * Caixa (Paulo, 26/11/2026: "o painel web ficou bom pq tem caixas nas coisas"; pílulas com contorno e linhas soltas
     * saíram): todo item de lista, botão e pílula é uma caixa cheia de vidro, sem contorno, como os cartões das Fileiras.
     * No alto contraste a caixa ganha o fio claro, para a borda não depender só do tom.
     */
    // Desde 28/11/2026 a cor vem do tema do sistema (SystemLook): vidro, azulejo ou grafite quente. Era 0x61464644.
    val CAIXA: Int get() = br.paulo.tvlauncher.settings.SystemLook.atual.caixa
    fun caixa(ctx: Context, raioDp: Int = RAIO): GradientDrawable = fundo(ctx, CAIXA, raioDp, if (altoContraste) BORDA else 0)

    /**
     * Caixa do CARTÃO das Fileiras (Revisão, 10/12/2026: nas Configurações o cartão era 1,06:1 do fundo, quase sumia).
     * Nos temas de vidro a caixa é grafite a 34%, que sobre um fundo já escuro mal se vê; o cartão ganha branco a 10%
     * (cinza neutro, nunca azulado), ainda abaixo do foco (branco a 16% + fio creme), que continua sendo o mais claro.
     * Nos outros temas a caixa já é quase opaca e fica como era.
     */
    fun caixaDoCartao(ctx: Context, raioDp: Int = RAIO): GradientDrawable =
        if (br.paulo.tvlauncher.settings.SystemLook.atual.vidro && !altoContraste) fundo(ctx, CARTAO_VIDRO, raioDp) else caixa(ctx, raioDp)
    const val CARTAO_VIDRO = 0x1AFFFFFF

    /**
     * A cor da capa de quem não tem foto (filme, rádio, gênero, assunto, pessoa): grafite neutro com um toque do laranja,
     * mais ou menos forte conforme a [semente] (o mesmo nome dá sempre o mesmo tom). Só a paleta, nunca roxo, verde ou
     * rosa (Paulo, 27/11/2026: as capas coloridas por título destoavam do padrão). Puro.
     */
    fun corCapa(semente: String): Int {
        val n = Math.floorMod(semente.lowercase().filter { it.isLetterOrDigit() }.hashCode(), TONS_CAPA)
        val t = 0.06f + n * 0.05f   // 6% a 26% de laranja
        val a = GRAFITE_CAPA; val b = ACENTO
        fun c(sh: Int) = ((a shr sh and 0xFF) + (((b shr sh and 0xFF) - (a shr sh and 0xFF)) * t)).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (c(16) shl 16) or (c(8) shl 8) or c(0)
    }
    private const val GRAFITE_CAPA = 0xFF2E2C2A.toInt()
    /** O quadro da capa sem foto nas Fileiras do Ouvir (a CapaOuvir escurece 72% por cima): grafite quente. */
    const val GRAFITE_QUADRO = 0xFF77736D.toInt()
    private const val TONS_CAPA = 5

    /** O cartão em foco no padrão das Fileiras (Paulo aprovou a prévia, 26/11/2026): caixa mais clara e quase opaca. */
    const val FOCO_CARTAO = 0xF53E3D3A.toInt()

    /** O foco escurece o texto? Só no Quadro (texto escuro sobre branco); no Fio e no Véu o texto acende para o creme pleno. */
    fun focoEscurece(ctx: Context): Boolean = focoAtual(ctx) == br.paulo.tvlauncher.settings.FocusStyle.BOX

    /**
     * Cor do texto focado. No Fio, o texto ganha uma sombra difusa (6 dp, preto a 45%): some no fundo escuro e segura a
     * leitura quando o fundo atrás é claro, o ponto fraco do Fio (coordenador, 22/11/2026).
     */
    internal fun pintarFocado(t: TextView, foco: Boolean, escura: Int) {
        val ctx = t.context
        if (focoEscurece(ctx)) { if (foco) t.setTextColor(escura); return }
        if (foco) t.setTextColor(TEXTO)
        if (focoAtual(ctx) == br.paulo.tvlauncher.settings.FocusStyle.LINE) {
            if (foco) t.setShadowLayer(dp(ctx, 6).toFloat(), 0f, 0f, 0x73000000) else t.setShadowLayer(0f, 0f, 0f, 0)
        }
    }

    /**
     * Matiz escuro de uma cor (dono, 10/11/2026, decisão 3): mistura [cor] com o [FUNDO], ficando só [quanto] da cor.
     * Os cards coloridos da HOME mantêm a identidade (TV coral, Séries roxo…) sem brigar com banners e com a pintura.
     */
    fun matiz(cor: Int, quanto: Float = 0.42f): Int {
        fun canal(desloc: Int) = ((cor shr desloc and 0xFF) * quanto + (FUNDO shr desloc and 0xFF) * (1 - quanto)).toInt()
        return (0xFF shl 24) or (canal(16) shl 16) or (canal(8) shl 8) or canal(0)
    }

    /** A mesma cor com outra opacidade ([a] de 0 a 255): o véu escuro do player é o [FUNDO] a 80%, por exemplo. */
    fun alfa(cor: Int, a: Int): Int = (a.coerceIn(0, 255) shl 24) or (cor and 0xFFFFFF)

    fun dp(ctx: Context, v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    // ------------------------------------------------------------------ peças básicas

    /** Um TextView já no papel certo (tamanho, peso, cor). [conteudo] pode ficar vazio e ser trocado depois. */
    fun texto(ctx: Context, papel: Papel, conteudo: CharSequence = ""): TextView = TextView(ctx).apply {
        aplicar(this, papel)
        text = conteudo
    }

    /**
     * Texto com marcadores "• " de recuo pendurado: a 2ª linha de um item alinha com a letra, não com a bolinha (varredura de
     * melhorias, 02/12/2026). Chame DEPOIS de [aplicar] (a medida usa o tamanho da letra). Texto sem "• " no começo de linha sai igual.
     */
    fun marcadores(t: TextView, conteudo: CharSequence) {
        val s = conteudo.toString()
        if (!s.contains("• ")) { t.text = conteudo; return }
        val recuo = Math.ceil(t.paint.measureText("• ").toDouble()).toInt()
        val sp = android.text.SpannableString(conteudo)
        var i = 0
        while (i < s.length) {
            var fim = s.indexOf('\n', i); if (fim < 0) fim = s.length
            if (s.startsWith("• ", i)) sp.setSpan(android.text.style.LeadingMarginSpan.Standard(0, recuo), i, minOf(fim + 1, s.length), android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            i = fim + 1
        }
        t.text = sp
    }

    /** Põe um TextView que já existe no papel (para telas antigas migrarem aos poucos). */
    fun aplicar(t: TextView, papel: Papel) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, papel.sp)
        t.typeface = fonte(papel.peso)
        t.setTextColor(papel.cor)
        t.isAllCaps = papel.caixaAlta
        t.letterSpacing = papel.espaco
        t.includeFontPadding = false   // sem o "colchão" de cima e de baixo da fonte: o espaço fica por conta da grade
    }

    /** Letra de mostrador (o relógio do descanso, 18-96 sp): fora da escala dos [Papel], que é para telas de ler. */
    fun letraMostrador(t: TextView, sp: Float) = t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)

    /** O dourado do pôr do sol (régua do descanso). */
    const val OURO = 0xFFFFC27A.toInt()

    /** Fundo arredondado. [borda] = cor do fio (0 = sem fio). */
    fun fundo(ctx: Context, cor: Int, raioDp: Int = RAIO, borda: Int = 0, espessuraDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            setColor(cor)
            cornerRadius = dp(ctx, raioDp).toFloat()
            if (borda != 0) setStroke(dp(ctx, espessuraDp), borda)
        }

    /** Vidro sem desfoque (o desfoque de verdade só existe em janela; ver [AvisoTv]): tinta escura + fio claro. */
    /** Vidro escuro, sem contorno (padrão único, 26/11/2026: caixa cheia, sem fio); o fio só no alto contraste. */
    fun vidro(ctx: Context, raioDp: Int = RAIO): GradientDrawable = fundo(ctx, vidroTinta(), raioDp, if (altoContraste) VIDRO_BORDA else 0)

    /**
     * Caixa sobre foto (descanso, barra da HOME) no tema do sistema (28/11/2026): Vidro = o vidro escuro de sempre;
     * Azulejos e Aconchego = a cor da caixa do tema, com no máximo 70% de opacidade para a foto ainda aparecer.
     */
    fun vidroTinta(tema: br.paulo.tvlauncher.settings.SystemLook = br.paulo.tvlauncher.settings.SystemLook.atual): Int =
        if (tema.vidro) VIDRO_TINTA
        else (minOf(tema.caixa ushr 24, 0xB3) shl 24) or (tema.caixa and 0xFFFFFF)

    // ------------------------------------------------------------------ foco (UMA regra no app inteiro)

    /**
     * Foco de CARD: cresce 8%, ganha anel branco de 3 dp e sobe (sombra). [anel] desenha por cima do card, então serve
     * para card com imagem (banner de app). Chame uma vez por card.
     */
    fun focoCard(v: View) = StyleFocus.focoCard(v)

    /**
     * Foco de LINHA de lista: a linha vira pílula branca e os textos dela escurecem. [textos] = os TextViews da linha
     * com o papel de cada um, para a cor voltar certa quando o foco sai.
     */
    fun focoLinha(v: View, vararg textos: Pair<TextView, Papel>) = StyleFocus.focoLinha(v, *textos)

    // ------------------------------------------------------------------ componentes

    /** Nome de grupo, em caixa alta e apagado ("CLIMA", "PRÓXIMOS 9 DIAS"). */
    fun secao(ctx: Context, nome: String): TextView = texto(ctx, Papel.SECAO, nome).apply {
        setPaddingRelative(dp(ctx, 4), dp(ctx, E3), 0, dp(ctx, E1))
    }

    /**
     * Linha de opção, a peça de toda lista (Configurações, Extras, Rotinas…): título, explicação embaixo e, à direita,
     * [direita] (valor "Escuro ›", um interruptor ou nada). Já vem focável, com o foco padrão.
     */
    fun linhaOpcao(ctx: Context, titulo: String, explicacao: String? = null, direita: View? = null): LinearLayout {
        val t = texto(ctx, Papel.CORPO, titulo)
        val e = explicacao?.let { texto(ctx, Papel.LEGENDA, it).apply { setPaddingRelative(0, dp(ctx, 4), 0, 0) } }
        val coluna = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(t)
            if (e != null) addView(e)
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 56)
            setPaddingRelative(dp(ctx, E2 + 4), dp(ctx, 12), dp(ctx, E2 + 4), dp(ctx, 12))
            isFocusable = true
            isClickable = true
            addView(coluna, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (direita != null) addView(direita, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(ctx, E2) })
            val pares = mutableListOf(t to Papel.CORPO)
            if (e != null) pares += e to Papel.LEGENDA
            if (direita is TextView) pares += direita to Papel.CORPO
            // Valor comprido ("aprendendo (0 de 5 dias)") não espreme o título a uma palavra por linha (auditoria de
            // 27/11/2026, Cuidar de longe): o valor fica com no máximo 45% da linha e quebra ele mesmo.
            if (direita is TextView) addOnLayoutChangeListener { v, l, _, r, _, ol, _, or_, _ ->
                if (r - l != or_ - ol) {
                    val max = ((r - l - v.paddingStart - v.paddingEnd) * 0.45f).toInt()
                    if (max > 0 && direita.maxWidth != max) { direita.maxWidth = max; v.post { v.requestLayout() } }
                }
            }
            focoLinha(this, *pares.toTypedArray())
            nomePelosTextos(this)
        }
    }

    /**
     * Linha que o leitor de tela e a automação (MCP elementos_na_tela, acessibilidade do próprio app) leem pelo nome
     * (Revisão na Sala, 03/12/2026: na TV ao vivo e na lista de canais do player o nó da linha vinha sem texto). O nome
     * junta os textos à vista de dentro dela, na hora em que o leitor pergunta (a linha reciclada ou o "Fora do ar" que
     * chega depois já saem certos). Fica de fora quem tem um interruptor dentro: aí o padrão do Android lê o estado dele,
     * e um nome fixo o esconderia.
     *
     * Nunca numa linha de ListView/GridView (ou RecyclerView): o RecycleBin do AbsListView troca o delegate por null
     * quando a linha passa pela pilha de sobras (notifyDataSetChanged, rolagem). Lá, o getView escreve
     * `contentDescription = textosAVista(linha)` depois de preencher (PlayerListaTela, ListWithSheet.preencher).
     */
    fun nomePelosTextos(linha: View) = StyleReader.nomePelosTextos(linha)

    /**
     * O papel que o leitor de tela fala: um clicável que é TextView ou LinearLayout sai "sem papel" (o TalkBack só lê o texto),
     * e quem ouve não sabe que dá para apertar. Chama "botão" (Sofy, 09/12/2026; `AuditoriaTelasTest`, "SEM PAPEL"). Interruptor e
     * caixa de marcar ficam com o papel que já têm.
     */
    fun papelDeBotao(host: View, info: android.view.accessibility.AccessibilityNodeInfo) = StyleReader.papelDeBotao(host, info)

    /** [papelDeBotao] sem mexer no nome: para botões e linhas que já têm texto próprio. Não vale em linha de ListView (ver [nomePelosTextos]). */
    fun comoBotao(v: View) = StyleReader.comoBotao(v)

    /**
     * Os textos à vista dentro de [v], separados por vírgula; null se há um interruptor dentro ou nenhum texto. Pura o bastante para teste.
     * Texto marcado como fora da leitura (IMPORTANT_FOR_ACCESSIBILITY_NO, um "—" decorativo) não entra; texto com descrição
     * própria entra pela descrição (o "✓  Dentro do alvo" do Placar é lido "Dentro do alvo", sem o símbolo; caça de 03/12/2026).
     */
    fun textosAVista(v: View): String? = StyleReader.textosAVista(v)

    /**
     * O valor à direita de uma linha ("Escuro ›"), em branco suave. Era laranja; a crítica de design (19/11/2026) deixou
     * o laranja só para marca, foco e progresso, e valor não é nenhum dos três.
     */
    fun valor(ctx: Context, texto: String, seta: Boolean = true): TextView =
        texto(ctx, Papel.CORPO, if (seta) "$texto  ›" else texto).apply {
            setTextColor(TEXTO_2); setTag(R.id.estilo_cor_normal, TEXTO_2)
        }

    /**
     * Pílula: o chip do topo da HOME (clima, despertador, timer, "diga o que quer ver"), que o dono aprovou
     * (10/11/2026: "gosto dela"). Vidro escuro com fio claro; com foco, fica branca e o texto escurece.
     * [icone] opcional, 20 dp. Os textos vão em [addView] depois, como num LinearLayout comum.
     */
    /** [vidro] = false: sem fundo próprio (pílula dentro de uma cápsula de vidro, como no topo da HOME); o foco é o mesmo. */
    fun pilula(ctx: Context, icone: Drawable? = null, focavel: Boolean = true, vidro: Boolean = true): LinearLayout = StyleCard.pilula(ctx, icone, focavel, vidro)

    /**
     * Nome que não parte palavra no meio (auditoria com dados, 27/11/2026: "Caça-palavra/s", "Quebra-ca/beça", "Siste/ma").
     * Palavra com hífen pode quebrar logo depois do hífen (um espaço de largura zero vira o ponto de quebra) e, se ainda
     * assim a maior palavra não couber na largura do texto, a letra diminui até [minFator] do tamanho original. Vale
     * para o texto de agora e para os que vierem depois (setText).
     */
    /**
     * Os pedaços que o Android não parte ao quebrar a linha (02/12/2026). Antes era "o texto entre espaços", e em japonês,
     * chinês e tailandês (sem espaço entre palavras) o nome inteiro virava uma "palavra": a letra caía para 80% em todo
     * cartão ("すっきりした画面", "หน้าจอและพลังงาน" a 13 sp no teste de submenus) mesmo cabendo em 2 linhas. O
     * BreakIterator de linha segue as mesmas regras do sistema (espaço, depois do hífen, entre ideogramas, dicionário
     * do tailandês).
     */
    fun pedacosSemQuebra(t: String, local: java.util.Locale): List<String> = StyleCard.pedacosSemQuebra(t, local)

    fun semPartirPalavra(tv: TextView, minFator: Float = 0.8f) = StyleCard.semPartirPalavra(tv, minFator)

    /**
     * Cartão (Paulo aprovou a prévia "Arte com véu", 26/11/2026): a peça das Fileiras fora da HOME. Uma caixa de vidro
     * com o ícone no centro e, embaixo dela, o nome; o [detalhe] aparece só no cartão em foco. Foco = caixa mais clara,
     * borda creme e ícone laranja ([fundoFocado], [corIconeNoFoco]). Use em fileiras de até 6 ([filaDeCartoes]).
     * [icone] = um tipo do [br.paulo.tvlauncher.home.IconeCard] ("wifi", "buscar", "grade"...).
     */
    fun cartao(ctx: Context, icone: String, nome: CharSequence, detalhe: CharSequence? = null, alturaDp: Int = CARTAO_ALTURA,
               aoClicar: (() -> Unit)? = null): LinearLayout = StyleCard.cartao(ctx, icone, nome, detalhe, alturaDp, aoClicar)

    /**
     * O foco do [cartao] para quem monta a própria caixa (capa de rádio, de podcast, ícone de jogo): o MESMO desenho,
     * num lugar só. Caixa mais clara com borda creme, nome em creme cheio e a caixa cresce um pouco; o ícone, quem
     * chama pinta com [corIconeNoFoco].
     */
    fun focarCartao(caixaV: View, nome: TextView?, foco: Boolean) = StyleCard.focarCartao(caixaV, nome, foco)

    /**
     * A cor do desenho de um ícone no tema atual (28/11/2026): no Aconchego, a cor exclusiva do ícone (IconPalette);
     * nos Azulejos, grafite escuro (o desenho fica sobre o azulejo colorido); no Vidro, o creme do texto secundário.
     */
    /**
     * Ícone solto (sem azulejo atrás: lista de menu, linha de ajuste) no tema atual: Aconchego e Azulejos = a cor
     * exclusiva do ícone; Vidro = o creme de sempre (TEXTO_2); alto contraste = TEXTO.
     */
    /** Ícone em repouso de um botão/tile (painel rápido, Casa): no Aconchego e nos Azulejos a cor dele; nos outros, [base]. */
    fun corEmRepouso(tipo: String, base: Int): Int = StyleCard.corEmRepouso(tipo, base)

    fun corDoIconeSolto(tipo: String): Int = StyleCard.corDoIconeSolto(tipo)

    /**
     * O azulejo grande de um ícone (coluna da esquerda das Configurações, telas guiadas) no tema atual: (fundo, traço).
     * Aconchego = caixa do tema com o traço na cor do ícone; Azulejos = a cor do ícone com traço escuro; Vidro = vidro
     * com traço creme; alto contraste = o laranja com traço escuro (o de antes).
     */
    fun azulejoDoIcone(tipo: String): Pair<Int, Int> = StyleCard.azulejoDoIcone(tipo)

    fun corDoIcone(tipo: String): Int = StyleCard.corDoIcone(tipo)

    /** Altura da caixa do [cartao] (dp): a dos cartões das Fileiras no tamanho médio. */
    const val CARTAO_ALTURA = 72

    /** Uma fileira de [cartao]s do mesmo tamanho, com [E2] entre eles; [colunas] fixa a largura (sobra vazio no fim). */
    fun filaDeCartoes(ctx: Context, cartoes: List<View>, colunas: Int = cartoes.size): LinearLayout = StyleCard.filaDeCartoes(ctx, cartoes, colunas)

    /** Nome de fileira no padrão das Fileiras: ícone pequeno + nome em CORPO, apagado (o "Configurações", "Ajustes"). */
    fun cabecaDeFila(ctx: Context, icone: String, nome: CharSequence): LinearLayout = StyleCard.cabecaDeFila(ctx, icone, nome)

    /** Cor de texto que escurece sozinha com o foco (para botões com fundo StateListDrawable: foco = branco). */
    fun textoFoco(): android.content.res.ColorStateList = android.content.res.ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(TEXTO_NO_FOCO, TEXTO))

    /** Superfície de linha/botão de lista: repouso = branco 6% com fio; foco = branco sólido (use com [focarLinha]). */
    fun superficie(ctx: Context, focado: Boolean): Drawable {
        val normal = caixa(ctx)
        return if (focado) fundoFocado(ctx, RAIO, normal) else normal
    }

    /**
     * Foco de linha para telas que montam a linha do seu jeito: troca o fundo ([superficie]) e escurece TODOS os textos
     * e ícones de linha de dentro dela (guardando a cor de cada um para devolver). Chame no setOnFocusChangeListener.
     */
    fun focarLinha(v: View, foco: Boolean) = StyleFocus.focarLinha(v, foco)

    /**
     * Só a parte do texto de [focarLinha], para telas que trocam o fundo do foco do seu jeito: no foco Quadro (placa
     * clara) os textos e ícones de linha de dentro de [v] viram a cor escura do foco; nos outros focos ficam como estão
     * (o azul da chuva, o creme suave). Sem isto o cartão "Agora" da Previsão ficava branco sobre branco no tema
     * Azulejos (Sala, 30/11/2026). Fora do foco, cada um volta à cor que tinha.
     */
    fun tingirNoFoco(v: View, foco: Boolean) = StyleFocus.tingirNoFoco(v, foco)

    /** Pinta textos e ícones de dentro de [g] com [cor]; null = volta cada um à cor que tinha. */
    internal fun tingir(g: ViewGroup, cor: Int?, icone: Int? = cor) {
        for (i in 0 until g.childCount) when (val f = g.getChildAt(i)) {
            is TextView -> {
                if (f.getTag(R.id.estilo_cor_normal) == null) f.setTag(R.id.estilo_cor_normal, f.currentTextColor)
                f.setTextColor(cor ?: f.getTag(R.id.estilo_cor_normal) as Int)
            }
            // Só ícone de linha muda de cor; ilustração (o sol 3D do clima) fica como está.
            // (ou o que pediu com a etiqueta tingir_no_foco: a moeda da cotação na asa, branca sobre o foco branco.)
            is ImageView -> if (f.drawable is IconeLinha || f.drawable is IconeApp || f.getTag(R.id.tingir_no_foco) == true) {
                if (icone != null) f.setColorFilter(icone) else f.clearColorFilter()
            }
            is ViewGroup -> tingir(f, cor, icone)
        }
    }

    /** Botão: pílula sólida (primário) ou translúcida (secundário). Foco = branco + cresce. */
    fun botao(ctx: Context, rotulo: String, primario: Boolean = true): TextView = texto(ctx, Papel.CORPO, rotulo).apply {
        gravity = Gravity.CENTER
        setPaddingRelative(dp(ctx, E3), dp(ctx, 10), dp(ctx, E3), dp(ctx, 10))
        minimumHeight = dp(ctx, 48) // alvo mínimo de 48 dp (10/12/2026): com letra normal o botão tinha 44 dp
        isFocusable = true
        isClickable = true
        comoBotao(this)
        // Caixa, não pílula (26/11/2026): o primário um tom mais claro que o secundário.
        val normal = if (primario) fundo(ctx, SUPERFICIE_ALTA, RAIO, if (altoContraste) BORDA else 0) else caixa(ctx)
        background = normal
        setOnFocusChangeListener { v, foco ->
            v.background = if (foco) fundoFocado(ctx, RAIO, normal) else normal
            (v as TextView).setTextColor(TEXTO)
            pintarFocado(v, foco, TEXTO_NO_FOCO)
            v.animate().scaleX(if (foco) ESCALA_CARD else 1f).scaleY(if (foco) ESCALA_CARD else 1f)
                .setDuration(FOCO_MS).setInterpolator(desacelera).start()
        }
    }

    /**
     * Barra de dicas do controle, embaixo, em toda tela que não é a HOME: pares tecla → ação.
     * Ex.: `barraDicas(ctx, "▲▼" to "escolher", "OK" to "mudar", "VOLTAR" to "sair")`.
     */
    /**
     * A barra de dicas do controle (tecla numa pílula + o que ela faz). ÚNICA no sistema (crítica de design 19/11/2026):
     * as telas de ajustes, a cruz (Rádio, Jogos, Despertador), as listas e o menu usam esta mesma peça, com o mesmo
     * tamanho, cor e espaço. Antes havia 4 desenhos diferentes.
     */
    fun barraDicas(ctx: Context, vararg dicas: Pair<String, String>): ViewGroup = StyleScreen.barraDicas(ctx, *dicas)

    /**
     * Estado vazio ou de erro: ícone, o que aconteceu, o que fazer e até dois botões. O corpo mora em
     * [StyleDialog.estadoVazio] (09/12/2026, para o Estilo.kt encolher); aqui só repassa.
     */
    fun estadoVazio(ctx: Context, icone: Drawable?, titulo: String, texto: String, vararg botoes: TextView): LinearLayout =
        StyleDialog.estadoVazio(ctx, icone, titulo, texto, *botoes)

    /**
     * Título de tela, com a margem segura da TV. Uma só altura e um só tamanho em todas as telas
     * (antes: Roboto Light 34 sp nas Configurações, nada na Previsão, 24 sp em outras).
     */
    /** Marca do título de tela ([tituloTela]): a Moldura o acha para montar o cabeçalho da barra única. */
    const val TAG_TITULO = "estilo-titulo-tela"

    fun tituloTela(ctx: Context, titulo: String): TextView = StyleScreen.tituloTela(ctx, titulo)

    /** Entrada suave de uma tela/painel: some → aparece em [TRANSICAO_MS], subindo 12 dp. */
    fun entrar(v: View) {
        v.alpha = 0f; v.translationY = dp(v.context, 12).toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(TRANSICAO_MS).setInterpolator(desacelera).start()
    }

    /** Fundo padrão de tela lisa: [FUNDO] com um brilho azulado bem suave no alto à esquerda (como a HOME Escuro). */
    /**
     * Fundo de TODA tela que não é a HOME (10/11/2026, dono: "tem menu fora de padrão"): o MESMO grafite da HOME no tema
     * Escuro (Fundos.kt, desenharFundoEscuro), em vez da textura pontilhada antiga (drawable fundo.jpg) e dos cinzas
     * soltos de cada tela. Telas de lista ficam em fundo liso mesmo no tema Galeria (decisão 1: vidro só com imagem atrás).
     */
    fun fundoTela(ctx: Context): Drawable = StyleScreen.fundoTela(ctx)

    /**
     * Fundo das telas de ENTRADA (Configurações, Rádio, Podcasts, Jogos): no jeito Barra (ScreenStyle.STRIP) é a foto
     * nítida da HOME escurecendo embaixo, atrás da fileira; nos outros jeitos, o mesmo de [fundoTela].
     */
    fun fundoEntrada(ctx: Context): Drawable = StyleScreen.fundoEntrada(ctx)

    /**
     * Tela cuja raiz já pinta o grafite na tela toda: a cor de fundo da janela (tema) por baixo é uma camada de tela
     * cheia a mais em cada quadro, que ninguém vê (13/11/2026, medido na Sala com "mostrar sobreposição"). Tira essa cor.
     * Chamado para toda tela pelo LauncherApp (onActivityStarted); só age quando a raiz é o grafite e ocupa a janela.
     */
    fun tirarCorDaJanelaSeCoberta(a: android.app.Activity) = StyleScreen.tirarCorDaJanelaSeCoberta(a)

    /**
     * Molde de tela de lista (um só para o app inteiro): fundo da HOME, margem da HOME, título no tamanho de título e a
     * coluna onde a tela põe as linhas. Devolve (raiz para o setContentView, coluna).
     */
    fun telaLista(ctx: Context, titulo: String, subtitulo: String? = null, dicas: Boolean = true): Pair<View, LinearLayout> = StyleScreen.telaLista(ctx, titulo, subtitulo, dicas)

    /**
     * Linha de texto focável, a mesma das Configurações: superfície clara, foco = pílula branca com texto escuro e um
     * leve aumento. Para telas que só têm uma frase por linha (Extras, Casa, Calibração...).
     */
    fun linhaTexto(ctx: Context, conteudo: CharSequence = ""): TextView = StyleScreen.linhaTexto(ctx, conteudo)

    /**
     * Informação do item em foco num catálogo (Filmes, Séries; coerência visual parte 2, 12/11/2026): EM CIMA da grade,
     * como o destaque da HOME. Nome em 24 sp e, na mesma linha, a estrela da nota em âmbar e o resto em LEGENDA:
     * "Resident Evil   ★ 7,3  ·  2026  ·  Prime Video  ·  você parou em 20%".
     */
    fun infoFoco(nome: String, nota: Float?, resto: List<String>): CharSequence = StyleScreen.infoFoco(nome, nota, resto)

    /** LayoutParams de uma linha dentro da coluna do [telaLista]: largura toda, 8 dp entre linhas. */
    fun lpLinha(ctx: Context) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, E1) }

    /** Para quem precisa de um container com o fundo padrão e a margem segura já aplicados. */
    fun telaBase(ctx: Context): FrameLayout = StyleScreen.telaBase(ctx)

    /** Escurecido atrás de um diálogo: a tela de trás fica visível mas não compete. */
    const val VEU = 0xB3000000.toInt()
    /** Cartão de diálogo: quase opaco (lê-se por cima de qualquer coisa), com o fio do vidro. */
    const val CARTAO = 0xF51C1C1A.toInt()

    /**
     * Põe [tela] (um [dialogo], já com o véu) numa janela [d] de tela cheia, sem título e sem o fundo do tema. As
     * cópias destas 5 linhas em cada diálogo viraram esta função (refatoração 21/11/2026).
     */
    fun vestir(d: android.app.Dialog, tela: View) {
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(tela)
        d.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }

    /**
     * Diálogo único (confirmar, permitir, aviso parado), já com o véu; no jeito Guiado, a faixa de baixo. O corpo mora em
     * [StyleDialog.dialogo] (09/12/2026, para o Estilo.kt encolher); aqui só repassa, com os mesmos padrões.
     */
    fun dialogo(ctx: Context, sobre: String?, titulo: CharSequence, mensagem: CharSequence?, botoes: List<TextView>,
                icone: Drawable? = null, larguraDp: Int = 640, faixa: Boolean = true): FrameLayout =
        StyleDialog.dialogo(ctx, sobre, titulo, mensagem, botoes, icone, larguraDp, faixa)

    /**
     * Lista de escolha por cima da tela, no jeito da cruz: painel à direita, coluna sem caixas, OK escolhe e VOLTAR fecha.
     * O corpo mora em [StyleList.lista] (08/12/2026, para o Estilo.kt encolher); aqui só repassa, com os mesmos padrões.
     */
    fun lista(ctx: Context, titulo: CharSequence, itens: List<CharSequence>, marcadas: Collection<Int> = emptyList(),
              aoFechar: (() -> Unit)? = null, rodape: CharSequence? = null, focoNaMarcada: Boolean = true,
              focoInicial: Int? = null, entrar: Boolean = true, separarUltimo: Boolean = false,
              aoVoltar: (() -> Unit)? = null, valores: List<CharSequence?> = emptyList(),
              aoEscolher: (Int) -> Unit): android.app.Dialog =
        StyleList.lista(ctx, titulo, itens, marcadas, aoFechar, rodape, focoNaMarcada, focoInicial, entrar, separarUltimo,
            aoVoltar, valores, aoEscolher)

    /**
     * Rótulo de [lista] com a informação útil numa 2ª linha menor e creme, como a linha de baixo da cruz
     * ("Dune 2021 1080p WEBRip" / "Português (Brasil) · ↓ 44 mil").
     */
    fun comInfo(nome: CharSequence, info: String): CharSequence {
        if (info.isBlank()) return nome
        val sb = android.text.SpannableStringBuilder(nome).append('\n')
        val ini = sb.length
        sb.append(info)
        sb.setSpan(android.text.style.RelativeSizeSpan(LISTA_FONTE_INFO / LISTA_FONTE), ini, sb.length, 0)
        sb.setSpan(android.text.style.ForegroundColorSpan(CrossLook.COR_SUB), ini, sb.length, 0)
        return sb
    }

    /** Medidas da [lista] (dp/sp numa tela de 960 x 540). */
    const val LISTA_LARGURA = 470
    const val LISTA_LARGURA_VALORES = 580
    const val LISTA_FONTE = 24f
    const val LISTA_FONTE_POSICAO = 17f
    /** A 2ª linha de um rótulo [comInfo]: 18 sp, o texto padrão do Google para TV (o mesmo da linha de baixo da cruz). */
    const val LISTA_FONTE_INFO = 18f
    const val LISTA_FONTE_VALOR = 20f
    /** Vizinhos: 24 sp viram ~20 sp na tela (a escada da cruz é 0,6; aqui a lista é de ler, então encolhe menos). */
    const val LISTA_ESCALA = 0.85f
    const val LISTA_ALFA_LONGE = 0.5f
    const val LISTA_FONTE_MARCA = 20f
    /** Dicas do pé: 16 sp, o mínimo da casa (idosos); as do Rádio usam 14 na tecla. */
    const val LISTA_FONTE_DICA = 18f   // régua 22/11/2026: mínimo 18 sp
    const val LISTA_FOCO_MS = DesignTokens.MS_QUICK   // era 180 (padrão único, 26/11/2026)
    const val LISTA_ENTRAR_MS = DesignTokens.MS_FAST   // era 260
    /** Cada linha chega este tanto depois da vizinha (a "onda" da cruz é 16 ms por passo). */
    const val LISTA_ONDA_MS = 18L
    const val LISTA_ONDA_MAX_MS = 120L
    /** Altura guardada para as dicas embaixo da lista (pílula de ~26 dp + 14 de vão). */
    const val LISTA_RESERVA_DICAS = 44
}
