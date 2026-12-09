package br.paulo.tvlauncher

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import br.paulo.tvlauncher.web.BrowserRules
import br.paulo.tvlauncher.web.BrowserTyping

// Cursor e "digitar na página" do navegador (achado F5), tirados de BrowserActivity.kt (refatoração G, fase 5):
// mover o cursor e rolar, saltar na barra de cima, o toque do OK e entrar/sair do modo digitar.

private val BrowserActivity.teclado get() = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager

/** Depois de um toque na página: o elemento em foco aceita texto? Entra (ou sai) do modo digitar conforme a resposta. */
internal fun BrowserActivity.conferirCampo() {
    val w = web
    w.evaluateJavascript(BrowserTyping.SCRIPT) { r ->
        if (w !== web) return@evaluateJavascript
        if (BrowserTyping.isEditable(r)) entrarNaDigitacao() else sairDaDigitacao(false)
    }
}

internal fun BrowserActivity.entrarNaDigitacao() {
    val w = web
    digitando = true
    w.isFocusableInTouchMode = true   // também liga o focusable
    // Sem foco no WebView as teclas iriam para a barra: fica fora do modo digitar (o cursor segue mandando).
    if (!w.requestFocus()) { digitando = false; w.isFocusable = false; return }
    // O Chromium pediu o teclado no toque, mas o Android recusou (o WebView não tinha foco): pede de novo, agora com foco.
    w.post { if (digitando && w === web) teclado.showSoftInput(w, 0) }
}

/** Volta o controle ao cursor: fecha o teclado, solta o foco do WebView (vai para a barra) e, com [blur], tira o foco do campo. */
internal fun BrowserActivity.sairDaDigitacao(blur: Boolean) {
    if (!digitando) return
    digitando = false
    if (!webPronto()) return
    if (blur) runCatching { web.evaluateJavascript(BrowserTyping.BLUR, null) }
    runCatching { teclado.hideSoftInputFromWindow(web.windowToken, 0) }
    web.isFocusable = false   // desliga também o focusableInTouchMode; o foco volta para um botão da barra
}

/** Move o cursor; encostado no fundo, ou logo abaixo da barra com a página já rolada, a seta rola a página (o cursor fica). */
internal fun BrowserActivity.mexer(e: KeyEvent) {
    val passo = BrowserRules.cursorStep(e.repeatCount)
    var dx = 0; var dy = 0
    when (e.keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> dy = -passo
        KeyEvent.KEYCODE_DPAD_DOWN -> dy = passo
        KeyEvent.KEYCODE_DPAD_LEFT -> dx = -passo
        KeyEvent.KEYCODE_DPAD_RIGHT -> dx = passo
    }
    val w = raiz.width.toFloat(); val h = raiz.height.toFloat()
    // Barra de cima (Voltar, Endereço, Início, Favoritos): sem isso o cursor, a 4-6 px por toque, nunca chegava lá.
    // Seta para cima perto do topo (página sem rolagem) teleporta o cursor para a barra; dentro dela, esquerda/direita
    // saltam de botão em botão e para baixo volta à página.
    if (cy < barra.height) {
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> { cy = barra.height + 24f; cursor.mover(cx, cy); return }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { saltarNaBarra(dx > 0); return }
            else -> return
        }
    }
    if (dy < 0 && cy <= barra.height + passo * 4 && web.scrollY <= 0) {
        cy = barra.height / 2f; cursor.mover(cx, cy); focarSobOCursor(); return
    }
    val borda = Estilo.dp(this, 72).toFloat()   // perto da borda a seta já rola a página (antes só no último pixel)
    val rolar = (dy < 0 && cy <= barra.height + borda && web.scrollY > 0) ||
        (dy > 0 && cy >= h - borda) ||
        (dx < 0 && cx <= passo && web.scrollX > 0) ||
        (dx > 0 && cx >= w - passo - 1)
    if (rolar) web.scrollBy(dx * 4, dy * 4)
    else {
        cx = (cx + dx).coerceIn(0f, w - 1); cy = (cy + dy).coerceIn(0f, h - 1)
        cursor.mover(cx, cy)
    }
}

/** Leva o cursor ao centro do botão seguinte (ou anterior) da barra de cima. */
internal fun BrowserActivity.saltarNaBarra(paraDireita: Boolean) {
    val centros = (0 until barra.childCount).map { barra.getChildAt(it) }
        .filter { it.visibility == View.VISIBLE && (it.isClickable || it.isFocusable) }
        .map { v -> val l = IntArray(2); v.getLocationInWindow(l); l[0] + v.width / 2f }
        .sorted()
    if (centros.isEmpty()) return
    val alvo = if (paraDireita) centros.firstOrNull { it > cx + 4f } ?: centros.last()
               else centros.lastOrNull { it < cx - 4f } ?: centros.first()
    cx = alvo; cursor.mover(cx, cy)
    focarSobOCursor()
}

/** Dentro da barra, o foco (anel) acompanha o botão sob o cursor; sem isso o anel ficava em "Voltar". */
internal fun BrowserActivity.focarSobOCursor() {
    for (i in 0 until barra.childCount) {
        val v = barra.getChildAt(i)
        if (v.visibility != View.VISIBLE || !v.isFocusable) continue
        val l = IntArray(2); v.getLocationInWindow(l)
        if (cx >= l[0] && cx <= l[0] + v.width) { v.requestFocus(); return }
    }
}

/** OK = um toque no ponto do cursor (vale para a página e para os botões da barra). */
internal fun BrowserActivity.tocar() {
    val naPagina = cy >= web.top
    if (!naPagina) sairDaDigitacao(true)   // botão da barra: o cursor volta a mandar
    val t = SystemClock.uptimeMillis()
    val baixo = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, cx, cy, 0)
    raiz.dispatchTouchEvent(baixo); baixo.recycle()
    raiz.postDelayed({
        val agora = SystemClock.uptimeMillis()
        val cima = MotionEvent.obtain(t, agora, MotionEvent.ACTION_UP, cx, cy, 0)
        raiz.dispatchTouchEvent(cima); cima.recycle()
        // Tocou num campo de texto do site? Dá tempo ao Chromium de pôr o foco nele e pergunta (BrowserTyping).
        if (naPagina) raiz.postDelayed({ if (webPronto() && telaCheia == null) conferirCampo() }, 200)
    }, 60)
}
