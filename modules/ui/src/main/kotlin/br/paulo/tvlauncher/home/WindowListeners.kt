package br.paulo.tvlauncher.home

import android.view.View
import android.view.ViewTreeObserver

/**
 * Ouvintes do observador da JANELA de uma Activity que se recria (a HOME), soltos no onDestroy.
 *
 * Por que existe (retrato da Sala, v485908, 04/12/2026): `recreate()` relança a Activity PRESERVANDO a janela (o Android
 * reaproveita a DecorView e o ViewRootImpl desde o 7.0), então o ViewTreeObserver é o mesmo de uma HOME para a outra. Cada
 * ouvinte posto nele (direto na DecorView ou numa view da tela, que se junta ao da janela ao entrar nela) segurava a HOME
 * velha para sempre: 6 recriações = 6 MainActivity presas, 5 ouvintes de foco + 1 de layout + 1 de desenho cada.
 *
 * Todo ouvinte vai direto no observador da DecorView (o mesmo da janela; antes de ela entrar na tela, o que se junta a ele)
 * e [soltar] tira todos. [decor] devolve a DecorView (criada já no onCreate: a tela é montada antes do setContentView).
 */
class WindowListeners(private val decor: () -> View?) {
    private val foco = ArrayList<ViewTreeObserver.OnGlobalFocusChangeListener>()
    private val layout = ArrayList<ViewTreeObserver.OnGlobalLayoutListener>()
    private val desenho = ArrayList<ViewTreeObserver.OnPreDrawListener>()

    private fun observador(): ViewTreeObserver? = decor()?.viewTreeObserver?.takeIf { it.isAlive }

    fun focus(l: ViewTreeObserver.OnGlobalFocusChangeListener) { foco += l; observador()?.addOnGlobalFocusChangeListener(l) }
    fun layout(l: ViewTreeObserver.OnGlobalLayoutListener) { layout += l; observador()?.addOnGlobalLayoutListener(l) }
    fun preDraw(l: ViewTreeObserver.OnPreDrawListener) { desenho += l; observador()?.addOnPreDrawListener(l) }

    /** Quantos estão postos (teste). */
    val count get() = foco.size + layout.size + desenho.size

    fun soltar() {
        observador()?.let { o ->
            foco.forEach { o.removeOnGlobalFocusChangeListener(it) }
            layout.forEach { o.removeOnGlobalLayoutListener(it) }
            desenho.forEach { o.removeOnPreDrawListener(it) }
        }
        foco.clear(); layout.clear(); desenho.clear()
    }
}

/**
 * Ouvintes no observador da janela só enquanto esta view está nela: entram no attach e saem no detach. Para telas que
 * se recriam (recreate() preserva a janela, ver [WindowListeners]) e views que saem da tela antes da Activity: a view velha
 * sai da janela e leva os ouvintes junto, em vez de ficar presa nela (caça de 04/12/2026).
 */
fun View.listenWhileAttached(
    focus: ViewTreeObserver.OnGlobalFocusChangeListener? = null,
    layout: ViewTreeObserver.OnGlobalLayoutListener? = null,
    scroll: ViewTreeObserver.OnScrollChangedListener? = null,
) {
    fun por(o: ViewTreeObserver) {
        focus?.let { o.addOnGlobalFocusChangeListener(it) }
        layout?.let { o.addOnGlobalLayoutListener(it) }
        scroll?.let { o.addOnScrollChangedListener(it) }
    }
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = por(v.viewTreeObserver)
        override fun onViewDetachedFromWindow(v: View) {
            v.viewTreeObserver.takeIf { it.isAlive }?.let { o ->
                focus?.let { o.removeOnGlobalFocusChangeListener(it) }
                layout?.let { o.removeOnGlobalLayoutListener(it) }
                scroll?.let { o.removeOnScrollChangedListener(it) }
            }
        }
    })
    if (isAttachedToWindow) por(viewTreeObserver)
}
