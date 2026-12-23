package br.paulo.tvlauncher.home

import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView

/**
 * Medição da HOME (03/12/2026). Na Sala cada quadro da HOME custa ~22 ms: ~11 ms na RenderThread e ~11 ms na placa de
 * vídeo, com a thread da tela em ~2 ms. Por isso a volta à HOME e qualquer animação dela ficam acima dos 16,7 ms de um
 * quadro a 60 Hz. O código não diz qual peça pesa: na tela de Rádio (30/11) foi o número de camadas de tela cheia, e só
 * desligando uma peça por vez na TV deu para achar.
 *
 * Este comando faz o mesmo na HOME:
 * - desligar: `EXTRAS --es o home_pecas --es desligar sombra,recorte` (a HOME se refaz já sem as peças);
 * - reduzir: `EXTRAS --es o home_pecas --es reduzir sombra_foco` liga uma redução candidata, que deixa a HOME com a mesma
 *   cara (ou quase) e custa menos se a peça pesar. A que baixar o tempo do quadro na Sala vira o padrão;
 * - voltar tudo: o mesmo comando com as duas listas vazias.
 * Fica só na memória do processo principal (a HOME roda nele): um REINICIAR também volta tudo.
 */
object HomeDrawDebug {
    /**
     * Cada peça que pode ser desligada:
     * - fundo: a foto/pintura de tela cheia;
     * - capa: a arte do item em foco;
     * - sombra: a elevation dos cards;
     * - sombra_texto: o setShadowLayer dos textos;
     * - recorte: os cantos arredondados (clipToOutline);
     * - textos: os textos;
     * - cards: tudo o que tem elevation;
     * - guardar_cards: os cards de cada mundo guardados para a volta (StripLayer, 04/12/2026); desligada, cada ▲▼ refaz
     *   todos os cards, o jeito antigo. Não é peça do desenho: [aplicar] não percorre nada por ela.
     * - fundo_gpu: a imagem pronta do fundo só na placa de vídeo (PhotoBackground, 04/12/2026); desligada, ela fica também
     *   na memória do app, o jeito antigo. Também não é peça do desenho.
     * - dica_cpu: a sessão de dica de desempenho da HOME (RenderHint, 07/12/2026); desligada, o governador da CPU decide
     *   sozinho, o jeito antigo. Vale na próxima volta à HOME.
     * - fade_leve: cards, nome do card, anel do foco e textos da linha do mundo esmaecem SEM camada fora da tela
     *   (StripLayer.fadeLeve, 09/12/2026). Com o padrão do Android (hasOverlappingRendering = true) cada view com alpha
     *   entre 0 e 1 é desenhada numa camada à parte e depois colada: na troca de mundo são até ~13 camadas por quadro
     *   (8 cards entrando + nomes + anel + 3 textos), e a Sala mostrava a troca presa em "Slow issue draw commands".
     *   Parada a HOME não muda nada (alpha 0 ou 1); só o meio do esmaecimento: cada filho recebe o alpha sozinho em vez
     *   do card inteiro (a placa aparece um pouco sob a arte durante os ~400 ms). Desligada, o jeito antigo.
     * - textos_linha / textos_cards / textos_outros: "textos" em três partes (09/12/2026). Na Sala, a troca de mundo perdia
     *   7,5-8,3% dos quadros com tudo ligado e 0% com "textos" desligado (2 rodadas), sem ganho em fundo, recorte ou
     *   cards em camada. As partes dizem qual texto pesa: o nome e a descrição do mundo (linha), os nomes dentro e embaixo
     *   dos cards (cards) ou o resto da HOME (ilha, relógio...), que se redesenha junto porque cada quadro da troca refaz a
     *   tela inteira.
     * - fora_<n> (10/12/2026): um só TextView de fora do StripLayer, pelo número que `EXTRAS --es o home_textos` mostra
     *   (ordem da árvore da HOME). Na Sala, "textos_outros" desligado levou a troca de mundo de 7-9% de quadros perdidos a
     *   0-0,3%, e "textos_linha"/"textos_cards" não mudaram nada: o peso está num texto fora da linha (ilha, relógio, barra
     *   de cima...), e só desligando um por vez dá para saber qual. Ex.: `--es desligar fora_0,fora_1`.
     * - nomes_trilho (10/12/2026): a faixa de mundos A (nome de cada mundo ao lado do ícone no trilho). Desligada, o trilho
     *   volta a ser só ícones e o conteúdo volta a começar em StripHome.MARGEM, para medir a troca de mundo com e sem nomes.
     * - nomes_camada (22/12/2026): os nomes do trilho em camada de hardware (StripLayer). Desligada, as letras voltam a ser
     *   redesenhadas a cada quadro da troca de mundo, e a RenderThread fica mais lenta a cada troca (#714).
     */
    val PECAS = listOf("fundo", "capa", "sombra", "sombra_texto", "recorte", "textos", "cards", "guardar_cards", "fundo_gpu", "dica_cpu", "fade_leve",
        "textos_linha", "textos_cards", "textos_outros", "nomes_trilho", "nomes_camada")

    /**
     * As reduções candidatas (03/12/2026), achadas lendo o código da HOME:
     * - sombra_texto_leve: a sombra dos textos sobre a foto com desfoque de 3 dp em vez de 10 (nome do mundo e descrição);
     * - recorte_banner: o recorte dos cantos só nos cards com banner à mostra (sem banner, a placa redonda já desenha os
     *   cantos e nada passa da borda). Mesma cara;
     * - sombra_foco: sombra (elevation) só no card em foco e no anel, não nos outros cards de 4 dp.
     *
     * Sala, 04/12/2026: nenhuma das três baixou o quadro (p90 25-31 ms), nem desligar fundo, sombra ou capa; o que domina é
     * "Slow issue draw commands", a RenderThread emitindo comandos. Por isso as de 04/12 cortam COMANDOS, não pixels:
     * - camada_cards: cada card parado vira uma camada de hardware (StripLayer). A cada quadro a RenderThread cola uma
     *   textura por card em vez de refazer placa, recorte, ícone e texto; nas setas os cards só andam, a camada não é
     *   refeita. O card em foco fica fora (o ícone dele se mexe e refaria a camada a cada quadro). Mesma cara;
     * - icones_parados: o ícone do mundo e o do card em foco param de se mexer (sem isto a HOME pede quadro sem parar,
     *   mesmo sem tecla). Muda a cara: só para medir quanto o movimento contínuo custa.
     * - texto_camada (09/12/2026): na troca de mundo, o nome e a descrição do mundo entram (alpha + subida) dentro de uma
     *   camada de hardware (ViewPropertyAnimator.withLayer). Sem ela, cada quadro dos ~300 ms redesenha as letras com a
     *   sombra de 10 dp de desfoque, e o desfoque de texto vira caminho no atlas (DrawAtlasPathOp no atrace da Sala);
     *   com ela, letras e sombra são desenhadas uma vez e cada quadro só cola a camada. Mesma cara.
     * - camada_fora (10/12/2026): cada texto visível de FORA do StripLayer (ilha, relógio, barra de cima...) vira uma camada
     *   de hardware. Na Sala, "textos_outros" desligado levou a troca de mundo de 7-9% de quadros perdidos a 0-0,3%: esses
     *   textos não mudam na troca, mas a arte de tela cheia muda e cada quadro refaz a tela inteira, então a RenderThread
     *   redesenha as letras deles (com a sombra de 8 dp de desfoque) a cada quadro. Na camada, letras e sombra são
     *   desenhadas uma vez (de novo só quando o texto muda: o relógio, uma vez por minuto) e cada quadro só cola a textura.
     *   Mesma cara. Custo: uma textura do tamanho de cada texto.
     *
     * Rolagem ◀▶ (10/12/2026; Sala: 10,9% de quadros lentos, p90 24 ms, quase tudo desenho na RenderThread). A cada passo
     * a capa de tela cheia anda (paralaxe), esmaece e, nos cards de Assistir, cresce sem parar; com ela, cada quadro refaz
     * a tela inteira, e os textos da linha e dos cards (sombra de 10 dp de desfoque) são redesenhados mesmo parados:
     * - sem_paralaxe: a capa não anda 8 dp a cada ◀▶ (HomeAmbient.deslizarArte). Muda a cara (sem o leve deslize): só para
     *   medir quanto os 450 ms de capa andando custam;
     * - capa_sem_zoom: a cena dos cards de Assistir para de crescer (CapaFoco). Muda a cara: mede o zoom de 14 s, que pede
     *   quadro sem fim enquanto o card tem o foco;
     * - camada_nomes: cada texto visível DENTRO do StripLayer (nome e descrição do mundo, nome debaixo de cada card) vira
     *   camada de hardware, como o camada_fora faz com os de fora. Nos ◀▶ esses nomes só andam e esmaecem: na camada, mover
     *   e esmaecer não redesenham as letras. Mesma cara. A descrição longa que rola sozinha refaz a camada a cada quadro
     *   (igual a hoje, mais a cópia da textura).
     * O esmaecer da capa já tem teste próprio: HOME_TESTE --ez capaAnima false (TesteHome).
     *
     * - subir_cpu (10/12/2026): a cada passo da cruz (▲▼ troca de mundo, ◀▶) a sessão de dica da HOME ([RenderHint])
     *   conta um quadro atrasado (o dobro do alvo) antes do 1º quadro do passo, e o sistema sobe a frequência já.
     *   Porquê: na Sala, desligar o fora_11 (contador vazio da ilha) zerou os quadros lentos da troca de mundo, mas foi a
     *   própria ferramenta que criou um laço (ela punha INVISIBLE, a ilha devolvia GONE: um layout por quadro, sem fim).
     *   Com quadros sem parar a CPU não desce de frequência entre as trocas, e o trace de 07/12 já mostrava a RenderThread
     *   61% do tempo em 1 GHz ou menos. Mesma cara; mede se a frequência é o que falta.
     *
     * - fundo_metade / fundo_quarto (10/12/2026): o PhotoBackground lê a foto com inSampleSize 2 (800x450) ou 4 (400x225)
     *   e faz a pronta (foto + véus) nesse tamanho; a placa estica para a tela. Cada quadro da troca copia a tela cheia
     *   a partir dessa textura: com 1/4 ou 1/16 dos pixels lidos, mede se a banda de memória da GPU pesa no quadro.
     *   Muda a cara (foto mais macia, sob o véu escuro); o quarto só para ver a curva.
     *
     * Menu de lista (StyleList, 23/12/2026; Sala, LG ligada: 11 a 21% dos quadros acima de 34 ms andando com ▲▼, contra
     * 0% na HOME). Valem ao abrir o menu; cada uma mede um suspeito:
     * - lista_sem_sombra: o nome das linhas sem sombra. Letra com sombra e transparência ganha uma camada por quadro;
     * - lista_sem_borda: a rolagem sem a borda que esmaece, que também desenha numa camada à parte;
     * - lista_camada: o nome de cada linha numa camada de hardware (mudar tamanho e transparência não redesenha as letras);
     * - lista_so_muda: a cada passo só se animam as linhas que mudam, e não todas;
     * - lista_rolar_se_muda: não anima a rolagem quando a lista já está no lugar (o Android anima 250 ms de zero).
     */
    val REDUCOES = listOf("sombra_texto_leve", "recorte_banner", "sombra_foco", "camada_cards", "icones_parados", "texto_camada", "camada_fora",
        "sem_paralaxe", "capa_sem_zoom", "camada_nomes", "subir_cpu",
        "fundo_metade", "fundo_quarto",   // fundo_opaco virou padrão (04/12/2026)
        "lista_sem_sombra", "lista_sem_borda", "lista_camada", "lista_so_muda", "lista_rolar_se_muda")

    private val SO_NO_STRIP = setOf("camada_cards", "icones_parados", "texto_camada", "sem_paralaxe", "capa_sem_zoom", "subir_cpu",
        "fundo_metade", "fundo_quarto",
        "lista_sem_sombra", "lista_sem_borda", "lista_camada", "lista_so_muda", "lista_rolar_se_muda")

    // As reduções de "Todos os apps" (apps_*, 10/12/2026) saíram: nenhuma mudou o quadro na Sala, nem sem imagens nem com
    // meia área desenhada (UI ~1 ms, issue ~8, GPU ~11; teto do aparelho).
    private val SO_NA_VIEW = setOf("guardar_cards", "fundo_gpu", "dica_cpu", "fade_leve", "nomes_camada")
    private const val SOMBRA_TEXTO_LEVE_DP = 3f
    private const val SOMBRA_CARD_PARADO_DP = 5f   // os cards fora de foco têm 4 dp; o em foco 10 e o anel 14

    @Volatile var desligadas: Set<String> = emptySet()
        private set

    @Volatile var reducoes: Set<String> = emptySet()
        private set

    /** Quanto o PhotoBackground divide a foto ao ler (fundo_metade = 2, fundo_quarto = 4; nenhuma = 1). Puro. */
    fun divisorDoFundo(r: Set<String> = reducoes): Int = when { "fundo_quarto" in r -> 4; "fundo_metade" in r -> 2; else -> 1 }

    /** A HOME aberta se refaz quando a lista muda (MainActivity põe aqui o recriar dela). */
    @Volatile var aoMudar: (() -> Unit)? = null

    /** Nomes conhecidos da lista do adb (separados por vírgula); o resto fica de fora. Puro (HomeDrawDebugTest). */
    fun ler(lista: String?, conhecidos: List<String> = PECAS): Set<String> =
        lista.orEmpty().split(',').map { it.trim().lowercase() }
            .filter { it in conhecidos || (conhecidos === PECAS && FORA.matches(it)) }.toSet()

    /** Um TextView de fora do StripLayer pelo número do inventário (`fora_3`). */
    private val FORA = Regex("fora_\\d{1,3}")

    /** A raiz da última HOME desenhada, para o inventário (fraca: não segura a HOME depois do onDestroy). */
    @Volatile private var ultimaRaiz: java.lang.ref.WeakReference<View>? = null

    fun comando(desligar: String?, reduzir: String? = null): String {
        desligadas = ler(desligar)
        reducoes = ler(reduzir, REDUCOES)
        aoMudar?.invoke()
        return "desligadas=${desligadas.joinToString(",").ifEmpty { "nenhuma" }}; " +
            "reducoes=${reducoes.joinToString(",").ifEmpty { "nenhuma" }}; " +
            "peças: ${PECAS.joinToString(",")},fora_<n> (ver home_textos); reduções: ${REDUCOES.joinToString(",")}"
    }

    /**
     * Aplica nas views da HOME. É chamado antes de cada quadro enquanto houver algo ligado, porque os cards são refeitos e
     * o foco troca a sombra deles depois. Só mexe no que está diferente (mexer de novo pediria outro quadro, sem fim). Com
     * as listas vazias não percorre nada.
     */
    fun aplicar(raiz: View) {
        if (ultimaRaiz?.get() !== raiz) ultimaRaiz = java.lang.ref.WeakReference(raiz)
        HomeFrameCensus.quadro(raiz)   // EXTRAS home_quadros: quem faz a HOME parada desenhar (só lê)
        // guardar_cards, fade_leve, camada_cards e icones_parados o StripLayer aplica ao desenhar, fundo_gpu o PhotoBackground: aqui
        // não percorrem nada.
        val p = desligadas - SO_NA_VIEW; val r = reducoes - SO_NO_STRIP
        if (p.isEmpty() && r.isEmpty()) return
        val d = raiz.resources.displayMetrics.density
        var fora = 0
        // Esconder só o que está VISIBLE: uma view GONE que a HOME devolve a GONE a cada layout (o contador da ilha) brigava
        // com o INVISIBLE daqui e virava um layout por quadro, sem fim, que enganou a medida da troca de mundo (10/12/2026).
        fun esconder(v: View) { if (v.visibility == View.VISIBLE) v.visibility = View.INVISIBLE }
        percorrer(raiz, null) { v, strip ->
            val nome = v.javaClass.simpleName
            if ("fundo" in p && (nome == "PhotoBackground" || nome == "WallpaperPluginView")) esconder(v)
            if ("capa" in p && nome == "CapaFoco") esconder(v)
            if ("cards" in p && v.elevation > 0f) esconder(v)
            if ("sombra" in p && v.elevation != 0f) v.elevation = 0f
            if ("recorte" in p && v.clipToOutline) v.clipToOutline = false
            if (v is TextView) {
                if ("sombra_texto" in p && v.shadowRadius > 0f) v.setShadowLayer(0f, 0f, 0f, 0)
                val n = if (strip == null) fora++ else -1
                if ("textos" in p || pedaco(v, strip) in p || (n >= 0 && "fora_$n" in p)) esconder(v)
                val leve = SOMBRA_TEXTO_LEVE_DP * d
                if ("sombra_texto_leve" in r && v.shadowRadius > leve) v.setShadowLayer(leve, v.shadowDx, v.shadowDy, v.shadowColor)
            }
            if ("sombra_foco" in r && v.elevation > 0f && v.elevation <= SOMBRA_CARD_PARADO_DP * d) v.elevation = 0f
            if ("recorte_banner" in r && v is ViewGroup) {
                val banner = bannerDe(v)
                if (banner != null) { val quer = banner.visibility == View.VISIBLE; if (v.clipToOutline != quer) v.clipToOutline = quer }
            }
            // camada_fora: só os textos à mostra (um escondido por alpha 0 ou pai oculto não ganha textura à toa)
            // camada_nomes: o mesmo para os textos de dentro da linha (StripLayer)
            if (v is TextView && (("camada_fora" in r && strip == null) || ("camada_nomes" in r && strip != null))) {
                val quer = if (v.isShown && v.alpha > 0f) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE
                if (v.layerType != quer) v.setLayerType(quer, null)
            }
        }
    }

    /**
     * `EXTRAS --es o home_textos`: cada TextView de fora do StripLayer, com o número que `fora_<n>` desliga, a classe
     * dele e a do pai, posição e tamanho na tela, visibilidade, e o que costuma pedir quadro sozinho (letreiro correndo,
     * camada, alpha, sombra). O texto vai cortado em 16 letras, só para reconhecer (relógio, nome da ilha...).
     */
    fun inventario(): String {
        val raiz = ultimaRaiz?.get() ?: return "home_textos: nenhuma HOME desenhada ainda (abra a HOME e repita)"
        if (Looper.myLooper() == Looper.getMainLooper()) return inventarioJa(raiz)
        var r = "home_textos: a thread da tela não respondeu em 2 s"
        val pronto = java.util.concurrent.CountDownLatch(1)
        Handler(Looper.getMainLooper()).post { r = inventarioJa(raiz); pronto.countDown() }
        pronto.await(2, java.util.concurrent.TimeUnit.SECONDS)
        return r
    }

    private fun inventarioJa(raiz: View): String {
        val linhas = mutableListOf<String>()
        val xy = IntArray(2)
        var fora = 0
        percorrer(raiz, null) { v, strip ->
            if (v !is TextView || strip != null) return@percorrer
            v.getLocationOnScreen(xy)
            val vis = when (v.visibility) { View.VISIBLE -> if (v.isShown) "vis" else "oculto_pai"; View.INVISIBLE -> "invis"; else -> "gone" }
            val extras = buildList {
                if (v.ellipsize == TextUtils.TruncateAt.MARQUEE && v.isSelected) add("letreiro")
                if (v.layerType != View.LAYER_TYPE_NONE) add("camada")
                if (v.alpha < 1f) add("alpha=${"%.2f".format(v.alpha)}")
                if (v.shadowRadius > 0f) add("sombra=${v.shadowRadius.toInt()}")
                if (v.animation != null) add("animacao")
            }
            val pai = (v.parent as? View)?.javaClass?.simpleName ?: "-"
            linhas += "fora_${fora++} ${v.javaClass.simpleName}<$pai ${xy[0]},${xy[1]} ${v.width}x${v.height} $vis" +
                (if (extras.isEmpty()) "" else " " + extras.joinToString(" ")) + " \"${v.text.toString().take(16).replace('\n', ' ')}\""
        }
        return "home_textos: ${linhas.size} fora do StripLayer\n" + linhas.joinToString("\n")
    }

    /** O banner do card do StripLayer: a ImageView de corte central filha direta da raiz do card. */
    private fun bannerDe(g: ViewGroup): ImageView? {
        for (i in 0 until g.childCount) {
            val c = g.getChildAt(i)
            if (c is ImageView && c.scaleType == ImageView.ScaleType.CENTER_CROP) return c
        }
        return null
    }

    /** Qual parte de "textos" é [v]: a linha do mundo, os cards (o resto dentro do StripLayer) ou o resto da HOME. */
    private fun pedaco(v: TextView, strip: StripLayer?): String = when {
        strip == null -> "textos_outros"
        v === strip.nome || v === strip.desc -> "textos_linha"
        else -> "textos_cards"
    }

    /** Percorre a árvore dizendo a cada view o StripLayer em que ela está (null = fora dele). */
    private fun percorrer(v: View, strip: StripLayer?, f: (View, StripLayer?) -> Unit) {
        f(v, strip)
        val dentro = v as? StripLayer ?: strip
        if (v is ViewGroup) for (i in 0 until v.childCount) percorrer(v.getChildAt(i), dentro, f)
    }
}
