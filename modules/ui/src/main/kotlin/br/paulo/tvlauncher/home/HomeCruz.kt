package br.paulo.tvlauncher.home

import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.widget.FrameLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R

/** Os filhos virtuais da cruz para o leitor de tela (HomeCruz.anunciar). Fora do companion: CrossMeasuresTest compara as medidas dele. */
private const val ID_A = 1
private const val ID_B = 2

/**
 * A tela inicial (a "barra única", [StripHome]): o estado (mundo e item em foco), as teclas e o TalkBack moram aqui; o
 * desenho é todo do [StripLayer]. A cruz de antes (linha de categorias + coluna) saiu da HOME em 01/12/2026 (Paulo: a HOME
 * é só a barra única); as constantes dela ficam no [Companion] porque as telas de Ouvir ([br.paulo.tvlauncher.listen.CruzOuvir]) ainda usam.
 * A lógica das teclas é a de [CruzLogica].
 */
class HomeCruz(ctx: Context, private val fonte: Typeface, private val fonteForte: Typeface) : FrameLayout(ctx) {

    /**
     * Um item da coluna. [abrir] roda no OK; [opcoes] no OK segurado (null = segurar é igual a apertar).
     * [progresso] (0..1): quanto já foi visto (filme, série, programa da TV ao vivo); vira uma barra embaixo do ícone.
     * [situacao]: o que está acontecendo agora com o item (no ar, parou em…): 1ª linha do canto de baixo à direita.
     */
    class Item(
        val id: String, val nome: String, val sub: String, val icone: Drawable,
        val abrir: () -> Unit, val opcoes: (() -> Unit)? = null, val aoEscolher: (() -> Unit)? = null,
        val progresso: Float? = null, val situacao: CruzLogica.Situacao? = null,
    ) {
        /** O mesmo item com outro menu do OK segurado (o "Trocar ícone" dos itens do Sofaly, HomeCrossTools). */
        fun comOpcoes(o: () -> Unit) = Item(id, nome, sub, icone, abrir, o, aoEscolher, progresso, situacao)
    }
    class Categoria(val cat: CruzLogica.Categoria, val nome: String, val icone: Drawable, val itens: List<Item>,
                    /** Só o ícone na linha (opção da categoria); o nome some mas guarda o lugar, nada se mexe. */
                    val soIcone: Boolean = false)

    companion object {
        // ---- posições (dp) e tamanhos: o lugar único para refinar
        val LINHA get() = CrossRhythm.atual.linha          // centro vertical da linha de categorias (onde a coluna cruza)
        val COLUNA get() = CrossRhythm.atual.coluna         // centro horizontal da coluna (onde a linha cruza)
        val ICONE_L get() = CrossRhythm.atual.iconeL         // ícone do item escolhido (o grande da cruz)
        val ICONE_A get() = CrossRhythm.atual.iconeA
        val CAT_L get() = CrossRhythm.atual.catL            // ícone de categoria na linha
        val CAT_A get() = CrossRhythm.atual.catA
        val ESCALA_PEQUENO get() = CrossRhythm.atual.escalaPequeno // item fora da escolha: 112 -> 67 dp; nome 32 -> 19 sp
        val PASSO_COLUNA get() = CrossRhythm.atual.passoColuna    // distância entre itens pequenos na coluna
        val VAO_ESCOLHIDO get() = CrossRhythm.atual.vaoEscolhido   // do centro do escolhido ao centro do vizinho de baixo (o grande ocupa mais)
        val VAO_CIMA get() = CrossRhythm.atual.vaoCima        // do centro do escolhido ao centro do vizinho de cima
        // Até 4 linhas por item nas telas de Ouvir (CruzOuvir); o item tem SUB_SOBRA dp a mais embaixo do ícone para o texto.
        const val SUB_LINHAS = 4
        const val SUB_SOBRA = 76
        const val TEXTO_TOPO = 9        // do topo do ícone ao topo do nome (o nome fica na metade de cima do ícone)
        const val PONTO = CrossLook.PONTO   // ponto laranja à esquerda do nome do escolhido
        val CAT_ESQUERDA get() = CrossRhythm.atual.catEsquerda    // centro da categoria logo à esquerda da coluna
        val CAT_DIREITA get() = CrossRhythm.atual.catDireita    // centro da 1ª categoria à direita (depois do texto mais longo)
        val PASSO_CATS get() = CrossRhythm.atual.passoCats     // entre categorias à direita
        val ROTULO_Y get() = CrossRhythm.atual.rotuloY
        const val ROTULO_VAO = 12f        // ritmos novos: do pé do nome do mundo ao topo do que está logo abaixo dele        // nome da categoria em foco, acima da linha à esquerda
        const val LARGURA_ITEM = 470    // ícone + texto do item
        // Largura do nome/linha de baixo do escolhido: termina FOLGA_CAT antes do ícone da 1ª categoria à direita, em
        // qualquer ritmo (22/11/2026, Sala v468193: em Ouvir o "Programas, notícias e conversas..." de Podcasts
        // encostava a ~13 px do Jogar porque a largura era fixa em 300 dp e o ritmo A aproximou as categorias).
        const val TEXTO_TETO = 300
        const val FOLGA_CAT = 32
        val TEXTO_MAX: Int get() = CruzLogica.larguraTexto(COLUNA, ICONE_L, CrossRhythm.atual.vaoTexto, PONTO + 10,
            CAT_DIREITA, CAT_L, FOLGA_CAT, TEXTO_TETO)
        const val TELA_L = 960f
        const val TELA_A = 540f
        // ---- fontes (sp): tabela do estudo 32 / 20 / 16 / 18
        const val FONTE_ESCOLHIDO = 32f // nome do item escolhido (fora da escolha fica 0,6 x = ~19)
        const val FONTE_ROTULO = CrossLook.FONTE_ROTULO   // nome da categoria em foco
        const val FONTE_SUB = 18f       // linha de baixo do item escolhido (18 sp = texto padrão do Google para TV; era 16)
        const val FONTE_CATEGORIA = 18f // nome das categorias na linha
        // ---- transparência dos vizinhos na coluna: a régua mora em CrossLook (o Estilo também usa)
        val ALFA_COLUNA: Map<Int, Float> get() = CrossLook.alfaColuna(Estilo.altoContraste)
        /** Item escolhido de outra coluna (fora do foco): 75% normal, inteiro no alto contraste. */
        val ALFA_ESCOLHIDO_FORA: Float get() = if (Estilo.altoContraste) 1f else 0.75f
        // ---- movimento (Paulo 18/11/2026: "mais suave e orgânico"): mola em vez de tempo fixo. A mola guarda a velocidade
        // quando a tecla vem no meio do caminho (nada "freia e recomeça"), e os vizinhos saem um pouco depois (onda).
        const val ONDA_MS = 16L         // atraso por passo de distância do item escolhido
        const val ONDA_MAX_MS = 64L
        const val REPETICAO_RAPIDA = 2
        // O som, segurando a seta, toca 1 vez a cada 3 itens (não metralha).
        const val SOM_A_CADA = 3
        const val APERTO = 0.92f        // "aperto" do ícone no OK: resposta no mesmo quadro do toque
        const val APERTO_MS = 70L
        const val MOVER_AVISO_MS = 600_000L   // a dica do reordenar fica até terminar
        const val NAO_ABRIU_MS = 4000L  // "Não deu para abrir" no lugar da linha de baixo
        const val FONTE_POSICAO = 18f   // "3 de 9"
        const val COR_CATEGORIA = 0xFFE8E2DA.toInt()
        const val COR_SUB = CrossLook.COR_SUB
    }

    /** Quanto os ícones se mexem (MovimentoAdaptativo); quem usa decide pelo aparelho e pelos quadros medidos. */
    var nivel: MovimentoAdaptativo.Nivel = MovimentoAdaptativo.Nivel.COMPLETO
        set(v) { if (field != v) { field = v; posicionar(animar = false) } }
    /** ▲ no 1º item saiu da cruz; o número é o repeatCount da tecla (0 = toque novo, >0 = vinha segurando). */
    var aoSubirTopo: ((Int) -> Unit)? = null
    /** Andou com uma seta (para a arte deslizar ao contrário: paralaxe, onda 3). Não vem na HOME nem na borda. */
    var aoPasso: ((CruzLogica.Tecla) -> Unit)? = null
    /** Som de cada passo (SonsCruz): quem usa decide se toca. */
    var aoSom: ((SonsCruz.Som, CruzLogica.Categoria?) -> Unit)? = null
    /** Mudou o item em foco (para o destaque/capa de quem usa) */
    var aoMudar: ((Categoria, Item) -> Unit)? = null
    /** OK num item (antes de [Item.abrir]): quem usa grava o "lembrado" da categoria. */
    var aoAbrir: ((CruzLogica.Categoria, String) -> Unit)? = null
    /** Itens lembrados (id da categoria -> id do item), lidos por quem usa; valem só na 1ª montagem. */
    var lembrados: Map<String, String> = emptyMap()
    /** O último item aberto ("categoria|item"); quem usa grava e devolve aqui na 1ª montagem (HOME refeita). */
    var ultimoAberto: String? = null

    /** Opções dos cards e da descrição da barra única (Ajuste fino). */
    var opcoesFaixa: StripHome.Options
        get() = strip.opcoes
        set(v) { strip.opcoes = v; posicionar(animar = false) }
    /** Banner de TV de um item da barra única (só apps); quem usa responde na thread principal. */
    var bannerDe: ((Item, (Drawable?) -> Unit) -> Unit)?
        get() = strip.bannerDe
        set(v) { strip.bannerDe = v }
    /**
     * Atualização de relógio (a barra de progresso anda a cada minuto): troca textos e barras no lugar, sem anunciar o
     * item em foco de novo (TalkBack/"Ler o foco") nem rodar aoMudar (arte, vitrine, mundo na ilha). Revisão, 30/11/2026.
     * Campo simples, sem setter (o #754 mostrou que um setter aqui refaz o modo a cada tique).
     */
    var silencioso = false
    /** Distância (dp) do pé da tela até o topo da linha do mundo, a cada mudança (camada dos widgets). */
    var aoMudarBase: ((Float) -> Unit)?
        get() = strip.aoMudarBase
        set(v) { strip.aoMudarBase = v }

    /** De onde o mundo veio no último passo (-1 de cima, +1 de baixo): a linha do mundo entra por esse lado. */
    private var direcaoFaixa = 0

    private var cats: List<Categoria> = emptyList()
    private var mapa = CruzLogica.Mapa(emptyList(), emptyList())
    private var estado = CruzLogica.Estado(0, emptyList())
    private var assinatura: List<String>? = null

    /** A camada da barra única: o desenho de tudo. */
    private val strip: StripLayer

    init {
        isFocusable = true
        isFocusableInTouchMode = false
        // Posição absoluta da esquerda para a direita, também em árabe (telas ar, 18/11/2026).
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        clipChildren = false
        clipToPadding = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        strip = StripLayer(ctx)
        addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // Ganhou o foco do controle: o leitor ouve o item na hora, pelo foco de acessibilidade num filho virtual ([anunciar]).
        // O TYPE_VIEW_FOCUSED que o Android manda sozinho não fala nada na TV (ver [anunciar]).
        setOnFocusChangeListener { _, ganhou ->
            posicionar(animar = false)
            anunciar(falar = ganhou)
        }
    }

    /** Troca o conteúdo. Mesmos ids: atualiza no lugar. Ids diferentes: refaz o estado e mantém o lugar ([CruzLogica.reajustar]). */
    fun definir(novas: List<Categoria>) {
        // nome e "só o ícone" entram na assinatura: renomear ou esconder o nome refaz a linha dos mundos (23/11/2026)
        val sig = novas.flatMap { c -> listOf("#" + c.cat.id + "|" + c.nome + "|" + c.soIcone) + c.itens.map { it.id } }
        val novoMapa = CruzLogica.Mapa(novas.map { it.cat }, novas.map { c -> c.itens.map { it.id } })
        if (sig == assinatura) {
            val antes = itemAtual()
            cats = novas
            strip.atualizarTexto(cats, estado.cat)
            // O item em foco mudou de texto ou ícone (canal novo, episódio novo): a arte e o TalkBack acompanham.
            val agora = itemAtual()
            val mudou = agora != null && (antes?.nome != agora.nome || antes.sub != agora.sub || antes.icone !== agora.icone || antes.situacao != agora.situacao)
            if (mudou && !silencioso) avisarMudanca()
            else if (mudou) anunciar(falar = false)   // tique de 1 min (Revisão, 01/12/2026): o texto do leitor acompanha, sem falar nem aoMudar
            return
        }
        estado = if (assinatura == null) CruzLogica.inicial(novoMapa, lembrados, ultimoAberto?.substringAfter('|'))
            else CruzLogica.reajustar(mapa, estado, novoMapa)
        // Reordenando: o foco segue o card que andou
        movendo?.let { id -> CruzLogica.focar(novoMapa, estado, id, cats.getOrNull(estado.cat)?.cat)?.let { estado = it } }
        if (voltarPendente) ultimoAberto?.let { u ->
            CruzLogica.focar(novoMapa, estado, u.substringAfter('|'), CruzLogica.Categoria.entries.firstOrNull { it.id == u.substringBefore('|') })
                ?.let { estado = it; voltarPendente = false }
        }
        assinatura = sig
        cats = novas
        mapa = novoMapa
        posicionar(animar = false)
        avisarMudanca()
    }


    /**
     * Voltando de um app (HOME ou VOLTAR): o foco vai para o item que abriu o último app, na categoria e posição dele
     * (dono, 18/11/2026; antes ia sempre para Assistir, quase sempre na TV). Se o item não está na cruz, fica onde estava.
     */
    fun voltarDoApp() {
        val u = ultimoAberto ?: return
        val cat = CruzLogica.Categoria.entries.firstOrNull { it.id == u.substringBefore('|') }
        // O app pode ainda não estar na coluna (aberto pela grade "Todos os apps": a coluna só o põe no topo quando a cruz
        // se refaz pelo último uso). Fica pendente e [atualizar] foca nele assim que ele aparecer.
        val e = CruzLogica.focar(mapa, estado, u.substringAfter('|'), cat) ?: run { voltarPendente = true; return }
        voltarPendente = false
        if (e == estado) return
        estado = e
        posicionar(animar = false); avisarMudanca()
    }

    private var voltarPendente = false

    /**
     * Reordenar (menu do card, como no Projectivy, 26/11/2026): com o id do card aqui, ◀ ▶ chamam [aoMover] (-1/+1, quem
     * usa grava a ordem nova e refaz a HOME; o foco segue o card) e OK, ▲ ▼ ou VOLTAR terminam ([pararDeMover]).
     */
    var movendo: String? = null
        private set
    private var aoMover: ((Int) -> Unit)? = null
    fun comecarAMover(id: String, mover: (Int) -> Unit) { movendo = id; aoMover = mover; avisoDeMover() }
    fun pararDeMover(): Boolean {
        if (movendo == null) return false
        movendo = null; aoMover = null
        strip.aviso(itemAtual()?.nome.orEmpty(), 1)
        return true
    }
    private fun avisoDeMover() {
        // Na tela só o nome do card que anda (Paulo, 26/11/2026: dicas de teclas saem de tudo); as teclas ficam para o leitor de tela.
        val nome = itemAtual()?.nome.orEmpty()
        strip.aviso(nome, MOVER_AVISO_MS)
        announceForAccessibility(context.getString(R.string.rw_reordenar_dica))
    }

    /**
     * Um app aberto FORA da cruz (grade "Todos os apps"): ao voltar, o foco vai nele, não em "Todos os apps"
     * (Paulo, 21/11/2026: "o destaque seja exatamente o último aplicativo selecionado"). Sem categoria: procura em todas.
     */
    fun marcarAberto(itemId: String) { ultimoAberto = "|$itemId" }

    /** HOME: Assistir; HOME de novo: a TV. */
    fun home() { aplicar(CruzLogica.Tecla.HOME) }

    fun itemAtual(): Item? = cats.getOrNull(estado.cat)?.itens?.getOrNull(estado.sel.getOrElse(estado.cat) { 0 })
    fun categoriaAtual(): Categoria? = cats.getOrNull(estado.cat)
    /** Os mundos montados agora, na ordem da linha (testes de tela). */
    fun categorias(): List<Categoria> = cats

    // ------------------------------------------------------------------ teclas

    /** Quantas vezes a tecla de agora já se repetiu (segurada): muda a mola e o som (ver [REPETICAO_RAPIDA]). */
    private var repeticao = 0

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        repeticao = event.repeatCount
        val t = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> CruzLogica.Tecla.ESQUERDA
            KeyEvent.KEYCODE_DPAD_RIGHT -> CruzLogica.Tecla.DIREITA
            KeyEvent.KEYCODE_DPAD_UP -> CruzLogica.Tecla.CIMA
            KeyEvent.KEYCODE_DPAD_DOWN -> CruzLogica.Tecla.BAIXO
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                event.startTracking()   // OK abre no SOLTAR; segurado vira opções (onKeyLongPress)
                return true
            }
            else -> return super.onKeyDown(keyCode, event)
        }
        if (movendo != null) {
            when (t) {
                CruzLogica.Tecla.ESQUERDA -> { if (repeticao == 0 || repeticao % 3 == 0) aoMover?.invoke(-1); avisoDeMover() }
                CruzLogica.Tecla.DIREITA -> { if (repeticao == 0 || repeticao % 3 == 0) aoMover?.invoke(+1); avisoDeMover() }
                else -> pararDeMover()
            }
            return true
        }
        return teclaFaixa(t)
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
        if (movendo != null) { pararDeMover(); return true }   // OK termina o reordenar (não abre o app)
        if (event.isTracking && !event.isCanceled) { aplicar(CruzLogica.Tecla.OK) }
        return true
    }

    /**
     * Uma tecla na barra única: [StripHome.passo] traduz (◀ ▶ = ▲ ▼ da coluna; ▲ ▼ = ◀ ▶ das categorias). Devolve false
     * só no ▲ do 1º mundo, que sai para a barra de cima (o Android procura o foco acima).
     */
    private fun teclaFaixa(t: CruzLogica.Tecla): Boolean {
        val sel = estado.sel.getOrElse(estado.cat) { 0 }
        val n = categoriaAtual()?.itens?.size ?: 0
        // Grade de 2 linhas (jeito dos cards): ◀ ▶ andam por coluna
        val linhas = categoriaAtual()?.let { if (strip.formato(it.cat).grade) 2 else 1 } ?: 1
        val p = StripHome.passo(t, estado.cat, sel, n, linhas = linhas)
        if (p.subirTopo) { aoSubirTopo?.invoke(repeticao); return false }
        p.paraSel?.let { irParaFaixa(it); return true }
        val tecla = p.tecla
        if (tecla == null) { if (repeticao == 0) aoSom?.invoke(SonsCruz.Som.BORDA, categoriaAtual()?.cat); return true }
        direcaoFaixa = when (tecla) { CruzLogica.Tecla.ESQUERDA -> -1; CruzLogica.Tecla.DIREITA -> 1; else -> 0 }
        aplicar(tecla)
        direcaoFaixa = 0
        return true
    }

    /** Grade de 2 linhas: pula direto para o card [alvo] do mesmo mundo (o mesmo som e aviso de um passo comum). */
    private fun irParaFaixa(alvo: Int) {
        val c = estado.cat
        if (alvo == estado.sel.getOrElse(c) { 0 }) return
        val rapida = repeticao >= REPETICAO_RAPIDA
        if (!rapida || repeticao % SOM_A_CADA == 0) aoSom?.invoke(SonsCruz.Som.ANDAR, categoriaAtual()?.cat)
        estado = estado.copy(sel = estado.sel.toMutableList().also { while (it.size <= c) it += 0; it[c] = alvo })
        posicionar(animar = true)
        avisarMudanca()
    }

    private fun aplicar(t: CruzLogica.Tecla) {
        val r = CruzLogica.passo(mapa, estado, t)
        if (r is CruzLogica.Resultado.Abrir) {
            aoSom?.invoke(SonsCruz.Som.ABRIR, categoriaAtual()?.cat)
            ultimoAberto = r.categoria.id + "|" + r.item
            aoAbrir?.invoke(r.categoria, r.item)
            apertar()
            // Um app que não abre (desinstalado no meio, sem tela de TV, recusado pelo Android) não falha em silêncio.
            try { itemAtual()?.abrir?.invoke() } catch (e: Exception) { naoAbriu() }
            return
        }
        val rapida = t != CruzLogica.Tecla.HOME && repeticao >= REPETICAO_RAPIDA
        val soar = !rapida || repeticao % SOM_A_CADA == 0
        if (r.estado == estado) {
            if (t != CruzLogica.Tecla.HOME && repeticao == 0) aoSom?.invoke(SonsCruz.Som.BORDA, categoriaAtual()?.cat)   // fim da coluna/linha
            return
        }
        val trocouCategoria = r.estado.cat != estado.cat
        if (t == CruzLogica.Tecla.HOME && trocouCategoria) direcaoFaixa = if (r.estado.cat < estado.cat) -1 else 1
        if (soar) aoSom?.invoke(if (trocouCategoria) SonsCruz.Som.GRUPO else SonsCruz.Som.ANDAR, cats.getOrNull(r.estado.cat)?.cat)
        estado = r.estado
        posicionar(animar = true)
        avisarMudanca()
        if (t != CruzLogica.Tecla.HOME && !rapida) aoPasso?.invoke(t)
    }

    /** O ícone do item escolhido "aperta" e volta: o toque foi entendido, no mesmo quadro. */
    private fun apertar() = strip.apertar(estado.sel.getOrElse(estado.cat) { 0 })

    /**
     * Quem usa avisa que o item não abriu (ou a abertura deu erro): a descrição vira "Não deu para abrir" por [NAO_ABRIU_MS],
     * e o leitor de tela fala. Depois volta ao texto de antes.
     */
    fun naoAbriu() {
        val aviso = context.getString(R.string.cruz_nao_abriu)
        strip.aviso(aviso, NAO_ABRIU_MS)
        announceForAccessibility(aviso)
    }

    /** "Remover animações" (acessibilidade) ou escala de animação 0 nas opções do desenvolvedor: tudo vai direto. */
    private fun semAnimacao() =
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

    private fun avisarMudanca() {
        val c = categoriaAtual() ?: return
        val i = itemAtual() ?: return
        // O leitor primeiro: o TalkBack pede o nó (getSource) à thread da tela, e cada ms de arte/vitrine antes conta.
        anunciar()
        i.aoEscolher?.invoke()
        aoMudar?.invoke(c, i)
    }

    override fun onWindowFocusChanged(temFoco: Boolean) {
        super.onWindowFocusChanged(temFoco)
        posicionar(animar = false)
    }

    /** Põe a barra no lugar do estado atual (animada ou de uma vez). */
    private fun posicionar(animar: Boolean) {
        strip.nivel = if (semAnimacao()) MovimentoAdaptativo.Nivel.PARADO else nivel
        strip.mostrar(cats, estado.cat, estado.sel.getOrElse(estado.cat) { 0 }, hasFocus() || isFocused, animar, direcaoFaixa)
    }

    /** Para o teste de tela da barra única: a linha do mundo, a descrição e os cards visíveis. */
    fun linhaDoMundo(): View = strip.linhaDoMundo()
    fun descricaoDoMundo(): TextView = strip.descricao()
    fun cardsDaFaixa(): List<View> = strip.cardsVisiveis()

    // ------------------------------------------------------------------ TalkBack

    /**
     * O leitor de tela ouve "Assistir, Séries, T1 E4" a cada passo, na hora (pedido do teste 100% e da Revisão, 03/12/2026).
     *
     * Por que assim (código do google/talkback, conferido 03/12/2026; caminhos em talkback/src/main/java/.../talkback):
     * - Na TV o TalkBack só fala quando o FOCO DE ACESSIBILIDADE vai para OUTRO nó (TYPE_VIEW_ACCESSIBILITY_FOCUSED, fila
     *   FLUSH_ALL, é o que os Ajustes do Android fazem: 0,2-0,5 s por tecla). O TYPE_VIEW_FOCUSED fala "" na TV
     *   (EventTypeViewFocusedFeedbackRule), e o foco do controle nunca sai da cruz.
     * - Trocar a descrição (TYPE_WINDOW_CONTENT_CHANGED) entra na fila atrás das outras falas, é cortada quando repete e
     *   apagada a cada tecla: 8 de 13 teclas mudas, as outras 3-4,6 s depois (Revisão, 03/12).
     * - Soltar e devolver o foco de acessibilidade ao mesmo nó (#1157) cai no filtro "clear and set" de propósito
     *   (AccessibilityEventProcessor.shouldDropRefocusEvent: mesmo nó em menos de 1 s = descarta): 12 de 13 mudas.
     * Então a cruz tem dois filhos virtuais, A e B ([provedor]); cada passo põe o foco de acessibilidade no que NÃO estava
     * (sempre outro id, até para o mesmo item) e manda o TYPE_VIEW_ACCESSIBILITY_FOCUSED dele com o rótulo novo. A cruz em
     * si fica muda (sem descrição no nó), para o leitor não parar nela.
     *
     * [falar] = false (tique de 1 min, foco perdido): só guarda o rótulo, sem evento nenhum.
     */
    private fun anunciar(falar: Boolean = true) {
        val c = categoriaAtual() ?: return
        val i = itemAtual() ?: return
        // As linhas do item sem o que a situação já diz, como na tela (o leitor falava "falta 1 h 36 min" duas vezes;
        // teste 100%, 24/11/2026).
        val linhas = CruzLogica.partes(i.sub, CruzLogica.tirarDoItem(i.situacao)).let { listOf(it.principal) + it.detalhes }.filter { it.isNotEmpty() }.joinToString("\n")
        val rotulo = listOf(c.nome, i.nome, i.situacao?.let { it.rotulo + " " + it.texto }.orEmpty(), linhas, posicaoNaFila(c)).filter { it.isNotEmpty() }.joinToString(", ")
        rotuloAtual = rotulo
        if (!falar || !isFocused || leitor?.isEnabled != true) { rotulos[vivo] = rotulo; return }
        val novo = if (vivo == ID_A) ID_B else ID_A
        rotulos[novo] = rotulo
        vivo = novo
        focarNoLeitor(novo)
        br.paulo.tvlauncher.input.VozFoco.anunciar(this)   // LER_FOCO: o foco não sai da cruz, então ela mesma avisa a voz
    }

    private val leitor: AccessibilityManager? = ctx.getSystemService(AccessibilityManager::class.java)
    /** O rótulo de cada filho virtual (um evento atrasado do id velho ainda fala o texto dele). Índice = id. */
    private val rotulos = arrayOfNulls<String>(3)
    /** O filho que mostra o item de agora. */
    private var vivo = ID_A
    /** O filho com o foco de acessibilidade (View.NO_ID = nenhum). */
    private var focoLeitor = View.NO_ID
    /** O rótulo de agora. Nunca na contentDescription do Android: gravar lá manda um TYPE_WINDOW_CONTENT_CHANGED. */
    private var rotuloAtual: String? = null

    override fun getContentDescription(): CharSequence? = rotuloAtual
    /** Quem grava a descrição (os testes) troca só o rótulo, sem aviso. */
    override fun setContentDescription(contentDescription: CharSequence?) { rotuloAtual = contentDescription?.toString() }

    /**
     * Manda o foco de acessibilidade para o filho [id]. Pelos pais (não pelo AccessibilityManager direto): o ViewRootImpl
     * anota o foco virtual e pede ao [provedor] para soltar o filho anterior (aqui nada, [focoLeitor] já é o novo).
     */
    private fun focarNoLeitor(id: Int) {
        val p = parent ?: return
        if (leitor?.isEnabled != true) return
        focoLeitor = id
        val e = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
        e.setSource(this, id)
        e.packageName = context.packageName
        e.className = android.widget.Button::class.java.name
        e.contentDescription = rotulos[id]
        e.isEnabled = true
        p.requestSendAccessibilityEvent(this, e)
    }

    /** Os dois filhos virtuais da cruz (A e B): só o [vivo] aparece, com o tamanho da cruz e o rótulo de agora. */
    private val provedor = object : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(id: Int): AccessibilityNodeInfo? {
            if (id == HOST_VIEW_ID) {   // não chamar this@HomeCruz.createAccessibilityNodeInfo(): ele volta aqui
                val h = AccessibilityNodeInfo.obtain(this@HomeCruz)
                onInitializeAccessibilityNodeInfo(h)
                h.contentDescription = null
                h.addChild(this@HomeCruz, ID_A)
                h.addChild(this@HomeCruz, ID_B)
                return h
            }
            if (id != ID_A && id != ID_B) return null
            val ativo = id == vivo
            val n = AccessibilityNodeInfo.obtain(this@HomeCruz, id)
            n.setParent(this@HomeCruz)
            n.packageName = context.packageName
            n.className = android.widget.Button::class.java.name
            n.contentDescription = rotulos[id]
            n.isEnabled = true
            n.isVisibleToUser = ativo
            n.isFocusable = ativo
            n.isFocused = ativo && isFocused
            n.isClickable = ativo
            n.isAccessibilityFocused = id == focoLeitor
            val r = Rect()
            if (ativo) { val o = IntArray(2); getLocationOnScreen(o); r.set(o[0], o[1], o[0] + width, o[1] + height) }
            @Suppress("DEPRECATION") n.setBoundsInParent(if (ativo) Rect(0, 0, width, height) else Rect())
            n.setBoundsInScreen(r)
            if (ativo) n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            n.addAction(if (id == focoLeitor) AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS
                else AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS)
            return n
        }

        override fun performAction(id: Int, action: Int, args: Bundle?): Boolean = when {
            id == HOST_VIEW_ID -> performAccessibilityAction(action, args)
            action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> { if (focoLeitor != id) focarNoLeitor(id); true }
            action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> if (focoLeitor == id) { focoLeitor = View.NO_ID; true } else false
            action == AccessibilityNodeInfo.ACTION_CLICK && id == vivo -> { aplicar(CruzLogica.Tecla.OK); true }
            else -> false
        }

        // Foco do controle = foco de acessibilidade, como nos Ajustes: o OK do TalkBack da TV compara os dois.
        override fun findFocus(focus: Int): AccessibilityNodeInfo? = when (focus) {
            AccessibilityNodeInfo.FOCUS_INPUT -> if (isFocused) createAccessibilityNodeInfo(vivo) else null
            AccessibilityNodeInfo.FOCUS_ACCESSIBILITY -> if (focoLeitor != View.NO_ID) createAccessibilityNodeInfo(focoLeitor) else null
            else -> null
        }
    }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = provedor

    // O evento leva a descrição do campo do Android, não a de [getContentDescription]: o do tique também vale aqui.
    override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
        super.onInitializeAccessibilityEvent(event)
        event.contentDescription = contentDescription
    }

    /**
     * Tudo o que se desenha dentro da cruz (StripLayer) é invisível para o leitor (NO_HIDE_DESCENDANTS): quem fala é a
     * cruz, pela descrição. Mesmo assim o Android avisava o TalkBack de cada setText, translationX, alpha, layout e
     * removeView lá dentro (cerca de 20 pedidos por passo, de views que o TalkBack não acha: "node is null" no log dele).
     * Aqui eles param (o teste pega isso nos passos do controle). A rolagem do texto que não cabe também é barrada antes,
     * pelo ReaderQuiet.Frame da raiz. Caça TalkBack lento, 02/12/2026.
     */
    override fun notifySubtreeAccessibilityStateChanged(child: View, source: View, changeType: Int) {
        if (child === strip) return
        super.notifySubtreeAccessibilityStateChanged(child, source, changeType)
    }

    override fun onRequestSendAccessibilityEvent(child: View, event: AccessibilityEvent): Boolean =
        child !== strip && super.onRequestSendAccessibilityEvent(child, event)

    /** O texto do evento é só o da cruz (a descrição): os textos escondidos do StripLayer entravam velhos no TYPE_VIEW_FOCUSED. */
    override fun dispatchPopulateAccessibilityEvent(event: AccessibilityEvent): Boolean {
        onPopulateAccessibilityEvent(event)
        return false   // como uma View sem filhos: quem junta textos de vários irmãos continua juntando
    }

    /** "3 de 9": quanto falta no mundo (só para o leitor de tela; na barra única o texto não aparece). */
    private fun posicaoNaFila(c: Categoria): String {
        val n = c.itens.size
        return if (n > 1) context.getString(R.string.cruz_posicao, estado.sel.getOrElse(estado.cat) { 0 } + 1, n) else ""
    }

    // A cruz em si é só a casa dos filhos virtuais ([provedor]): sem papel de botão, o TalkBack não para nela.
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = View::class.java.name
    }

    override fun performClick(): Boolean { super.performClick(); aplicar(CruzLogica.Tecla.OK); return true }
}
