package br.paulo.tvlauncher

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import br.paulo.tvlauncher.listen.IconeOuvir

// As peças desenhadas do player de podcast, tiradas de PodcastPlayerActivity.kt (refatoração G, fase 5): a barra de
// tempo (com os cortes dos capítulos) e o botão redondo da fileira. Eram classes internas da tela; agora recebem a tela.

/** A barra de tempo: trilho largo, parte ouvida na cor da marca e, com foco, um pino e o trilho mais alto. */
internal class PodcastTimeBar(private val tela: PodcastPlayerActivity) : View(tela) {
    var valor = 0f
        set(v) { if (field != v) { field = v; invalidate() } }
    var focada = false
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Onde começa cada capítulo (0..1): um corte fino no trilho. */
    var marcas = FloatArray(0)
        set(v) { if (!field.contentEquals(v)) { field = v; invalidate() } }
    private val corte = Paint().apply { color = 0xFF121212.toInt() }
    private val trilho = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF }
    private val cheio = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Estilo.ACENTO }
    private val pino = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Estilo.TEXTO }
    private val r = RectF()
    override fun onDraw(c: Canvas) = Rtl.espelhar(this, c) { desenhar(c) }   // em árabe enche da direita, do lado do tempo que passou

    private fun desenhar(c: Canvas) {
        val a = tela.dp(if (focada) 10f else 6f)
        val y = height / 2f
        r.set(0f, y - a / 2, width.toFloat(), y + a / 2); c.drawRoundRect(r, a / 2, a / 2, trilho)
        val x = width * valor
        if (valor > 0f) { r.right = maxOf(a, x); c.drawRoundRect(r, a / 2, a / 2, cheio) }
        for (m in marcas) if (m > 0.005f && m < 0.995f) { val mx = width * m; c.drawRect(mx - tela.dp(1.5f), y - a, mx + tela.dp(1.5f), y + a, corte) }
        if (focada) c.drawCircle(x.coerceIn(tela.dp(10f), width - tela.dp(10f)), y, tela.dp(10f), pino)
    }
}

/** Um botão redondo da fileira: ícone Linha (ou um texto, como "1,2x"); com foco, círculo claro e um pouco maior. */
internal class PodcastButton(private val tela: PodcastPlayerActivity, val lado: Int, val grande: Boolean) : View(tela) {
    private var ic: IconeOuvir? = null
    private var escrita: String? = null
    var focado = false
        set(v) { if (field != v) { field = v; animate().scaleX(if (v) 1.12f else 1f).scaleY(if (v) 1.12f else 1f).setDuration(br.paulo.tvlauncher.DesignTokens.MS_QUICK).start(); invalidate() } }
    var ligado = true
        set(v) { if (field != v) { field = v; invalidate() } }
    private val fundo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letra = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = tela.fonteForte }
    private val ponto = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Estilo.ACENTO }
    // O ícone do botão grande vai escuro sobre o laranja (o traço Linha claro sumia nele).
    private val escuro = android.graphics.PorterDuffColorFilter(0xFF161615.toInt(), android.graphics.PorterDuff.Mode.SRC_IN)

    init { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun icone(t: IconeOuvir.Tipo) { if (ic?.tipo != t) { ic = IconeOuvir(t); escrita = null; invalidate() } }
    fun escrito(t: String) { if (escrita != t) { escrita = t; ic = null; invalidate() } }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val raio = minOf(w, h) / 2f
        fundo.color = when {
            grande && !focado -> 0x33FFFFFF   // ⏯ maior, mas sem laranja: um só destaque na tela, o foco branco
            // Pente fino 19/11/2026: o foco era branco 25% (~1,6:1 contra o botão sem foco, abaixo dos 3:1 da WCAG
            // 1.4.11) e na Sala não dava para saber onde estava. Regra da casa: foco é BRANCO, ícone escuro em cima.
            focado -> Estilo.FOCO
            else -> 0x14FFFFFF
        }
        cv.drawCircle(w / 2, h / 2, raio, fundo)
        if (grande && focado) { fundo.color = Estilo.FOCO; fundo.style = Paint.Style.STROKE; fundo.strokeWidth = tela.dp(3f); cv.drawCircle(w / 2, h / 2, raio - tela.dp(1.5f), fundo); fundo.style = Paint.Style.FILL }
        val m = (raio * if (grande) 0.48f else 0.52f).toInt()
        ic?.let {
            it.setBounds(m, m, width - m, height - m)
            it.alpha = if (ligado || focado || grande) 255 else 140
            it.colorFilter = if (focado) escuro else null
            it.draw(cv)
        }
        escrita?.let {
            letra.color = if (focado) 0xFF161615.toInt() else Estilo.TEXTO; letra.textSize = h * 0.3f
            cv.drawText(it, w / 2, h / 2 - (letra.descent() + letra.ascent()) / 2, letra)
        }
        // Ligado (pular silêncios, timer): um ponto laranja embaixo, como o ponto do item escolhido da cruz.
        if (!grande && ic != null && ligado && (ic?.tipo == IconeOuvir.Tipo.SILENCIO || ic?.tipo == IconeOuvir.Tipo.DORMIR)) {
            cv.drawCircle(w / 2, h - tela.dp(7f), tela.dp(3.5f), ponto)
        }
    }
}
