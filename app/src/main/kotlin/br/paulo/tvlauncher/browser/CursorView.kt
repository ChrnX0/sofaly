package br.paulo.tvlauncher.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/**
 * O cursor do navegador (controle remoto sem mouse): um círculo claro com anel escuro, legível em qualquer página.
 * Só desenha; quem move e clica é a BrowserActivity. Não recebe toque (o clique passa para a página por baixo).
 */
class CursorView(ctx: Context) : View(ctx) {
    var x0 = 0f
    var y0 = 0f
    private val raio = 11f * ctx.resources.displayMetrics.density
    private val miolo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt() }
    private val anel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1E1E1E.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f * ctx.resources.displayMetrics.density
    }

    init { isClickable = false; isFocusable = false }

    fun mover(x: Float, y: Float) { x0 = x; y0 = y; invalidate() }

    override fun onDraw(c: Canvas) {
        c.drawCircle(x0, y0, raio, miolo)
        c.drawCircle(x0, y0, raio, anel)
    }
}
