package br.paulo.tvlauncher.home

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider

/**
 * Os dois filhos virtuais da cruz (A e B) para o leitor de tela: só o [HomeCruz.vivo] aparece, com o tamanho da cruz e o
 * rótulo de agora. O porquê dos dois filhos está em HomeCruz.anunciar. Saiu de HomeCruz.kt (fase 5 da refatoração G).
 */
internal class HomeCruzReader(private val cruz: HomeCruz) : AccessibilityNodeProvider() {
    override fun createAccessibilityNodeInfo(id: Int): AccessibilityNodeInfo? {
        if (id == HOST_VIEW_ID) {   // não chamar cruz.createAccessibilityNodeInfo(): ele volta aqui
            val h = AccessibilityNodeInfo.obtain(cruz)
            cruz.onInitializeAccessibilityNodeInfo(h)
            h.contentDescription = null
            h.addChild(cruz, ID_A)
            h.addChild(cruz, ID_B)
            return h
        }
        if (id != ID_A && id != ID_B) return null
        val ativo = id == cruz.vivo
        val n = AccessibilityNodeInfo.obtain(cruz, id)
        n.setParent(cruz)
        n.packageName = cruz.context.packageName
        n.className = android.widget.Button::class.java.name
        n.contentDescription = cruz.rotulos[id]
        n.isEnabled = true
        n.isVisibleToUser = ativo
        n.isFocusable = ativo
        n.isFocused = ativo && cruz.isFocused
        n.isClickable = ativo
        n.isAccessibilityFocused = id == cruz.focoLeitor
        val r = Rect()
        if (ativo) { val o = IntArray(2); cruz.getLocationOnScreen(o); r.set(o[0], o[1], o[0] + cruz.width, o[1] + cruz.height) }
        @Suppress("DEPRECATION") n.setBoundsInParent(if (ativo) Rect(0, 0, cruz.width, cruz.height) else Rect())
        n.setBoundsInScreen(r)
        if (ativo) n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
        n.addAction(if (id == cruz.focoLeitor) AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS
            else AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS)
        return n
    }

    override fun performAction(id: Int, action: Int, args: Bundle?): Boolean = when {
        id == HOST_VIEW_ID -> cruz.performAccessibilityAction(action, args)
        action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> { if (cruz.focoLeitor != id) cruz.focarNoLeitor(id); true }
        action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> if (cruz.focoLeitor == id) { cruz.focoLeitor = View.NO_ID; true } else false
        action == AccessibilityNodeInfo.ACTION_CLICK && id == cruz.vivo -> { cruz.aplicar(CruzLogica.Tecla.OK); true }
        else -> false
    }

    // Foco do controle = foco de acessibilidade, como nos Ajustes: o OK do TalkBack da TV compara os dois.
    override fun findFocus(focus: Int): AccessibilityNodeInfo? = when (focus) {
        AccessibilityNodeInfo.FOCUS_INPUT -> if (cruz.isFocused) createAccessibilityNodeInfo(cruz.vivo) else null
        AccessibilityNodeInfo.FOCUS_ACCESSIBILITY -> if (cruz.focoLeitor != View.NO_ID) createAccessibilityNodeInfo(cruz.focoLeitor) else null
        else -> null
    }
}
