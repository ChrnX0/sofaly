package br.paulo.tvlauncher.observer

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import br.paulo.tvlauncher.TvAccessibility

// A leitura da árvore de acessibilidade de uma tela (caixas de texto, foco, nós sem nome). Saiu do SofyScreenCheckTv na
// fase 5 da refatoração G, sem mudar nada.

/**
 * Lê a árvore: cada nó com texto vira uma caixa; guarda se existe algo focável. [raiz] já vem relida; cada filho é
 * relido com o mesmo [walk] (abaixo da API 33), e o que sumiu do app fica de fora com os filhos.
 */
internal fun SofyScreenCheckTv.ler(raiz: AccessibilityNodeInfo, nome: String, walk: TvAccessibility.Walk): SofyScreenCheck.Tela {
    val tudo = Rect().also { raiz.getBoundsInScreen(it) }
    val caixas = ArrayList<SofyScreenCheck.Caixa>()
    var foco = false
    var nos = 0
    var semNome = 0
    fun filho(n: AccessibilityNodeInfo, k: Int): AccessibilityNodeInfo? =
        runCatching { n.getChild(k) }.getOrNull()?.let { TvAccessibility.fresh(it, walk) }
    // Tem o que o TalkBack leria: texto, descrição, ou um filho (até 6 níveis) que tenha.
    fun comNome(n: AccessibilityNodeInfo?, nivel: Int): Boolean {
        if (n == null || nivel > 6) return false
        if (!(n.text ?: n.contentDescription).isNullOrBlank()) return true
        for (k in 0 until n.childCount) if (comNome(filho(n, k), nivel + 1)) return true
        return false
    }
    fun andar(n: AccessibilityNodeInfo?, nivel: Int) {
        if (n == null || nivel > 25) return
        nos++
        // Fora da vista (item rolado para fora de uma lista) não conta: a caixa dele vem com tamanho zero e virava
        // INVISIVEL ("DNS automático" no Diagnóstico, #518). O que a pessoa não vê também não se encavala.
        if (!n.isVisibleToUser) return
        if (n.isFocusable) { foco = true; if (!comNome(n, 0)) semNome++ }
        val t = (n.text ?: n.contentDescription)?.toString()
        // Só o nó folha: um ViewGroup repete o texto dos filhos e sobreporia tudo.
        if (!t.isNullOrBlank() && n.childCount == 0) {
            val r = Rect().also { n.getBoundsInScreen(it) }
            caixas += SofyScreenCheck.Caixa(t, r.left, r.top, r.right, r.bottom,
                peca = curto(n.className?.toString()).takeIf { it != "nada" }.orEmpty(), soDescricao = n.text.isNullOrBlank())
        }
        for (k in 0 until n.childCount) andar(filho(n, k), nivel + 1)
    }
    andar(raiz, 0)
    // De onde veio a árvore (#620): a classe da raiz, o título da janela e quantos nós. Um SEM_FOCO numa tela que tem
    // foco (o Despertador) aponta para a janela errada lida, não para a tela.
    val titulo = runCatching { raiz.window?.title?.toString() }.getOrNull().orEmpty().substringAfterLast('/').substringAfterLast('.')
    val janela = listOf(curto(raiz.className?.toString()), titulo).filter { it.isNotEmpty() && it != "nada" }.distinct().joinToString(" ") + " · $nos nós"
    return SofyScreenCheck.Tela(nome, tudo.width(), tudo.height(), caixas, foco, janela = janela, semNome = semNome, lidaEm = System.currentTimeMillis())
}
