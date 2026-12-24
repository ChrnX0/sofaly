package br.paulo.tvlauncher

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.robolectric.shadows.ShadowLooper

/** Ajudantes dos testes que abrem uma tela de verdade e mexem nela como a pessoa mexe (24/12/2026). */
object ScreenTestKit {
    fun all(v: View, out: MutableList<View> = ArrayList()): List<View> {
        out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), out)
        return out
    }

    /** Os textos à vista, na ordem da tela. */
    fun texts(root: View): List<String> = all(root).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }

    /** O que se clica: a linha, o cartão ou o botão que tem [text] escrito. */
    fun clickable(root: View, text: String): View {
        return all(root).filterIsInstance<TextView>().filter { it.text.toString().contains(text) }.firstNotNullOfOrNull { t ->
            generateSequence<View>(t) { it.parent as? View }.firstOrNull { it.isClickable }
        } ?: throw AssertionError("nada clicável com \"$text\" em ${texts(root)}")
    }

    /** Espera [ok] valer girando a tela: o trabalho de fundo roda em threads de verdade. */
    fun waitFor(ms: Long = 10_000, ok: () -> Boolean): Boolean {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) { ShadowLooper.idleMainLooper(); if (ok()) return true; Thread.sleep(20) }
        return ok()
    }

    fun press(a: android.app.Activity, key: Int) {
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }
}
