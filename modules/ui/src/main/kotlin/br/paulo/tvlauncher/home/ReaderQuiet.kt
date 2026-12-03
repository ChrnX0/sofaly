package br.paulo.tvlauncher.home

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout

/**
 * TalkBack lento na HOME (caça de 02/12/2026): na TV, com o TalkBack ligado, a fala do foco na HOME levava 2-6 s (nos
 * Ajustes do Android, 0,5-0,8 s) e o log dele enchia de "windowContentChanged: error, node is null". O Android avisa o
 * leitor de tela de TODA mudança de view (texto, contentDescription, visibilidade, layout), mesmo de uma view que ele não
 * enxerga: não confere se ela está escondida por um ancestral com IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS nem
 * se um ancestral está GONE (conferido no bytecode do Android 14: View.notifyViewAccessibilityStateChangedIfNeeded só
 * olha se a acessibilidade está ligada). Cada aviso vira um TYPE_WINDOW_CONTENT_CHANGED que o TalkBack recebe e tenta ler.
 *
 * Aqui mora a regra de quem não precisa avisar: uma mudança dentro de um pedaço que o leitor não vê. Quando o pedaço volta
 * a aparecer (visibilidade ou importância do ancestral mudam), o aviso sai do próprio ancestral, e o leitor relê tudo
 * abaixo dele. Medido em `HomeEventosLeitorTest`.
 */
object ReaderQuiet {
    /**
     * [source] está fora da árvore do leitor de tela abaixo de [top]: algum ancestral dele (não ele mesmo) esconde os
     * descendentes ou não está à vista. Ele mesmo não conta: a mudança pode ser justamente a dele sumir ou aparecer.
     */
    fun hidden(source: View, top: View): Boolean {
        var p = source.parent as? View
        while (p != null && p !== top) {
            if (p.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) return true
            if (p.visibility != View.VISIBLE) return true
            p = p.parent as? View
        }
        return false
    }

    /**
     * [v] fica de fora do leitor de tela, com tudo o que tem dentro, e sem avisar mudança nenhuma: para o que é só
     * enfeite (fundo vivo, arte do foco, relógio do descanso). A view precisa morar dentro de um [Frame].
     */
    fun decorative(v: View) {
        hideGroups(v)
        v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        enfeites += v
    }

    /**
     * Todo ViewGroup de [v] (ele também) vira NO_HIDE_DESCENDANTS. Para usar só dentro de um pedaço que o leitor já não
     * vê. Porquê: quando um ViewGroup que não é importante para o leitor e tem filhos muda (layout, translationX,
     * visibilidade de um filho), o Android passa o aviso para o ancestral importante mais perto
     * (ViewGroup.notifySubtreeAccessibilityStateChangedIfNeeded -> getParentForAccessibility(); conferido no bytecode do
     * Android 14), e o aviso sai com ELE como origem: um card do StripLayer andando virava "a cruz mudou" depois de cada
     * passo, e nenhum filtro sabia mais de onde vinha. Um grupo que esconde os descendentes fica com o aviso como seu,
     * e aí [hidden] / [Frame] / a cruz o descartam. Chamar depois de pôr os filhos (os que vierem depois não mudam).
     */
    fun hideGroups(v: View) {
        if (v !is ViewGroup) return
        v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        for (i in 0 until v.childCount) hideGroups(v.getChildAt(i))
    }

    /** Só a thread da tela mexe; fraco para não segurar view de tela que já saiu. */
    private val enfeites: MutableSet<View> = java.util.Collections.newSetFromMap(java.util.WeakHashMap())

    fun isDecorative(v: View) = v in enfeites

    /** Algum ancestral de [source] (ou ele mesmo), até [top], é enfeite ([decorative])? */
    fun inDecorative(source: View, top: View): Boolean {
        var p: View? = source
        while (p != null && p !== top) {
            if (isDecorative(p)) return true
            p = p.parent as? View
        }
        return false
    }

    /**
     * A raiz da HOME: só deixa subir o aviso de mudança que o leitor de tela consegue ver ([hidden], [decorative]).
     * Os eventos diretos (região viva, rolagem) de dentro de um enfeite também param aqui.
     */
    open class Frame(ctx: Context) : FrameLayout(ctx) {
        override fun notifySubtreeAccessibilityStateChanged(child: View, source: View, changeType: Int) {
            if (hidden(source, this) || inDecorative(source, this)) return
            super.notifySubtreeAccessibilityStateChanged(child, source, changeType)
        }

        override fun onRequestSendAccessibilityEvent(child: View, event: AccessibilityEvent): Boolean =
            !isDecorative(child) && super.onRequestSendAccessibilityEvent(child, event)
    }

    /**
     * Uma view que fala por todos os filhos (a pílula da Ilha: a descrição dela é a fila inteira): cada filho vira
     * [decorative], então sai da árvore do leitor e as mudanças dele (o relógio a cada minuto, o texto do timer a cada
     * segundo, as animações) não viram aviso. A mudança da própria view (descrição, visibilidade, focável) avisa como
     * sempre. Chamar depois de pôr os filhos.
     */
    fun speaksForChildren(g: ViewGroup) {
        for (i in 0 until g.childCount) decorative(g.getChildAt(i))
    }
}
