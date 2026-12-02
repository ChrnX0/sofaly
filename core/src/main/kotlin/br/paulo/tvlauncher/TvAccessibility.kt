package br.paulo.tvlauncher

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * O serviço de acessibilidade do launcher (AutorizaShizukuService, no :app) visto de fora do app (refatoração G,
 * 30/11/2026). O LauncherApp liga o [source] na partida (CoreHooks). [service] é null quando o serviço não está ligado,
 * igual a `AutorizaShizukuService.instancia`.
 */
object TvAccessibility {
    @Volatile var source: (() -> AccessibilityService?)? = null

    /**
     * O funil das teclas do serviço (AutorizaShizukuService.tecla), para a tecla falsa do adb (EXTRAS "tecla", no
     * :privilege) entrar pelo mesmo caminho das teclas de verdade. Recebe o [service] que quem chama já pegou.
     * Ligado no CoreHooks; sem ligar, null.
     */
    @Volatile var keyFunnel: ((AccessibilityService, KeyEvent) -> Boolean)? = null

    val service: AccessibilityService? get() = source?.invoke()

    val on: Boolean get() = service != null

    /**
     * O teclado da TV está na tela agora? Lido na hora, pelas janelas que o serviço já enxerga
     * (flagRetrieveInteractiveWindows): não precisa de evento a mais nem de inscrição. Sem o serviço, false. Era o
     * TecladoCelular.tecladoNaTela (refatoração G, 02/12/2026).
     */
    val keyboardOnScreen: Boolean get() = runCatching {
        service?.windows?.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } == true
    }.getOrDefault(false)

    /**
     * A janela ativa lida AGORA, não da memória do serviço (caça 02/12/2026, revisão da v483706: na barra única o nome do
     * item em foco só mudava na árvore 10 a 20 s depois, às vezes só na virada do minuto).
     *
     * Por quê (conferido no código do Android 14, AbstractAccessibilityServiceConnection/AccessibilityManagerService):
     * o serviço guarda os nós num cache e só sabe que um nó mudou pelos eventos "críticos" (foco, conteúdo mudou...).
     * Cada app só manda os tipos que a lista "relevantes" pede, e essa lista é calculada quando o serviço liga, quando
     * ele ainda não leu nada (mUsesAccessibilityCache = false: só typeWindowStateChanged e os tipos do XML). A 1ª leitura
     * da árvore liga mUsesAccessibilityCache, mas sem recalcular a lista: os apps (a HOME inclusive) seguem jogando fora
     * TYPE_VIEW_FOCUSED e TYPE_WINDOW_CONTENT_CHANGED, e o cache só se apaga num TYPE_WINDOW_STATE_CHANGED de qualquer
     * janela. A cruz da barra única não perde o foco (troca a descrição e manda TYPE_VIEW_FOCUSED de si mesma), então
     * o nó dela ficava velho até o próximo evento de janela.
     *
     * Conserto sem evento a mais: quem lê a tela sob pedido (MCP, ver_tela, conferência das telas) esquece o cache antes
     * de ler ([AccessibilityService.clearCache], API 33+). Abaixo da 33 não existe clearCache: [fresh] relê cada nó
     * (uma ida ao app por nó, só na leitura pedida). Ligar os eventos críticos para todos os apps (setCacheEnabled)
     * também resolveria, mas faria toda a TV mandar um evento por foco e por mudança de conteúdo para o launcher.
     */
    fun freshRoot(): AccessibilityNodeInfo? {
        val s = service ?: return null
        forgetCache(s)
        return runCatching { s.rootInActiveWindow }.getOrNull()
    }

    /** Esquece os nós guardados do serviço [s] (API 33+). true = esqueceu; abaixo da 33, false (use [fresh]). */
    fun forgetCache(s: AccessibilityService, sdk: Int = Build.VERSION.SDK_INT): Boolean =
        sdk >= Build.VERSION_CODES.TIRAMISU && runCatching { s.clearCache() }.getOrDefault(false)

    /**
     * Uma leitura da árvore (crie uma por percurso). Com o cache esquecido ([forgetCache], API 33+) os nós já vêm novos
     * e [node] não faz nada. Abaixo da 33 relê cada nó no app (refresh, sem cache), que é uma ida síncrona por nó: num app
     * travado cada uma pode levar 5 s. Por isso o [budget] (3 s por percurso): passado, os nós seguintes ficam com o que o
     * cache tem (velho talvez, mas a leitura termina), e o log avisa uma vez.
     */
    class Walk(
        private val sdk: Int = Build.VERSION.SDK_INT,
        private val budget: RefreshBudget = RefreshBudget(onExhausted = { ms ->
            runCatching { Log.w(TAG, "leitura da árvore: ${ms} ms relendo nós; o resto sai do cache") }
        }),
    ) {
        /**
         * O nó [n] como está agora, ou null quando ele sumiu do app (refresh false: a view saiu da tela). Quem percorre
         * pula esse nó e os filhos dele. Erro ao reler ou tempo estourado: fica o nó do cache.
         */
        fun node(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (sdk >= Build.VERSION_CODES.TIRAMISU || !budget.allows()) return n
            val vivo = runCatching { n.refresh() }.getOrElse { return n }
            return if (vivo) n else null
        }
    }

    /** O nó [n] lido com o percurso [walk] (ver [Walk.node]). null = sumiu: pule ele e os filhos. */
    fun fresh(n: AccessibilityNodeInfo, walk: Walk): AccessibilityNodeInfo? = walk.node(n)

    /** Um nó só, com um percurso só dele (ver [Walk.node]). */
    fun fresh(n: AccessibilityNodeInfo, sdk: Int = Build.VERSION.SDK_INT): AccessibilityNodeInfo? = Walk(sdk).node(n)

    /**
     * Percorre a árvore a partir de [root] (largura primeiro, até [maxNodes] nós lidos), cada nó como está agora ([walk]).
     * Nó que sumiu fica de fora com os filhos; [visit] devolve false para não descer nos filhos daquele nó.
     */
    fun walkFresh(root: AccessibilityNodeInfo, maxNodes: Int, walk: Walk = Walk(), visit: (AccessibilityNodeInfo) -> Boolean) {
        val fila = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var vistos = 0
        while (fila.isNotEmpty() && vistos < maxNodes) {
            val n = fresh(fila.removeFirst(), walk); vistos++
            if (n == null || !visit(n)) continue
            for (k in 0 until n.childCount) runCatching { n.getChild(k) }.getOrNull()?.let { fila.add(it) }
        }
    }

    private const val TAG = "TvLauncher.A11y"
}
