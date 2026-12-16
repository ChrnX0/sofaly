package br.paulo.tvlauncher.listen

import android.content.Context
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Shader
import android.view.View

/**
 * Os dois véus da [CruzOuvir] (de cima para baixo na tela toda e da esquerda até [larguraEsquerda]) num desenho só.
 * Antes eram duas Views com GradientDrawable: duas camadas a mais por quadro na placa de vídeo, e Rádio, Jogos e
 * Podcasts andavam a ~30 quadros/s na Sala (mediana 57-61 ms; a HOME, com 2-3 camadas, fica em 16 ms; 30/11/2026).
 * Mesma cor nos dois véus, então "esquerdo por cima do de cima" (SRC_OVER) dá o mesmo pixel num passe só
 * (SinglePassBackgroundTest compara com o desenho antigo: até 4/255 de arredondamento).
 */
class ColumnVeil(ctx: Context, private val larguraEsquerda: Int) : View(ctx) {
    private val pinta = Paint()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        pinta.shader = if (w > 0 && h > 0) shader(h, larguraEsquerda) else null
    }

    override fun onDraw(c: Canvas) {
        android.os.Trace.beginSection("ColumnVeil.onDraw")
        try { if (pinta.shader != null) c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), pinta) } finally { android.os.Trace.endSection() }
    }

    override fun hasOverlappingRendering() = false

    companion object {
        /** Véu de cima para baixo (escurece a arte em cima e embaixo). */
        val CIMA_BAIXO = intArrayOf(0x66121212, 0x22121212, 0xAA121212.toInt())
        /** Véu da esquerda (o texto da coluna fica sempre legível). */
        val ESQUERDA = intArrayOf(0xCC121212.toInt(), 0x99121212.toInt(), 0x00121212)

        /** Pinta o véu em (0, 0, w, h) de [c]: o mesmo desenho da View, para ir dentro do fundo de vidro (GlassDrawable.sobre). */
        fun pintar(c: Canvas, w: Float, h: Float, larguraEsquerda: Int) {
            if (w <= 0f || h <= 0f) return
            c.drawRect(0f, 0f, w, h, Paint().apply { shader = shader(h.toInt(), larguraEsquerda) })
        }

        /** O véu esquerdo por cima do de cima, como as duas Views antigas (GradientDrawable com cores espaçadas por igual). */
        fun shader(altura: Int, larguraEsquerda: Int): Shader = ComposeShader(
            LinearGradient(0f, 0f, 0f, altura.toFloat(), CIMA_BAIXO, null, Shader.TileMode.CLAMP),
            LinearGradient(0f, 0f, larguraEsquerda.toFloat(), 0f, ESQUERDA, null, Shader.TileMode.CLAMP),
            PorterDuff.Mode.SRC_OVER)
    }
}
