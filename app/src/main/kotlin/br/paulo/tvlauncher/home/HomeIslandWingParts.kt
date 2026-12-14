package br.paulo.tvlauncher.home

import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.resources.R

/**
 * As peças pequenas das asas da Ilha: o que o leitor de tela diz na hora, o texto que a Ilha mostra com o foco numa
 * peça da faixa, esconder os textos e compactar o que ficou só com ícone, a cor do ícone e o glifo do câmbio. Saíram de
 * HomeIslandWings.kt em 14/12/2026 sem mudar nada (só esconderTextos e corDoIconeDaAsa passaram de private a internal,
 * porque as asas, no outro arquivo, as chamam).
 */

/**
 * O que o leitor de tela diz em [v], calculado na hora em que ele pergunta (não fica velho como uma contentDescription
 * gravada: a hora e o clima mudam sozinhos). Acessibilidade, 02/12/2026.
 */
internal fun falaNaHora(v: View, texto: () -> String) {
    v.accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.contentDescription = texto()
        }
    }
}

/** Esconde os textos de [g] sem apagá-los: quem lê o texto continua lendo. */
internal fun esconderTextos(g: ViewGroup) {
    for (i in 0 until g.childCount) when (val f = g.getChildAt(i)) {
        is TextView -> f.visibility = View.GONE
        is ViewGroup -> esconderTextos(f)
    }
}

/**
 * Pílula que ficou só com o ícone (despertador, timer, vencimento): sem a folga que era do texto. O despertador tinha
 * 56 dp para um ícone de 20 (14 + 14 de margem e 8 entre ícone e texto), e no foco virava uma placa larga só com o ícone.
 * Agora 40 dp, quase redonda; a asa da esquerda encolhe e sobra espaço para o texto do foco na ilha (Revisão, 01/12/2026).
 */
internal fun compactarSoIcone(g: ViewGroup) {
    if (g.isFocusable && g is LinearLayout && (0 until g.childCount).none { (g.getChildAt(it) as? TextView)?.visibility == View.VISIBLE }) {
        // Só o último visível perde a margem do fim (era a folga até o texto). Entre a capa e as barras do "Tocando
        // agora" o espaço fica; zerar só as ImageView deixava as barras com 8 dp sobrando à direita (Revisão, #787).
        (0 until g.childCount).map { g.getChildAt(it) }.lastOrNull { it.visibility != View.GONE }?.let { v ->
            (v.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.marginEnd = 0; v.layoutParams = it }
        }
        g.setPaddingRelative(Estilo.dp(g.context, 10), 0, Estilo.dp(g.context, 10), 0)
        g.minimumWidth = Estilo.dp(g.context, 40)
    }
    for (i in 0 until g.childCount) (g.getChildAt(i) as? ViewGroup)?.let { compactarSoIcone(it) }
}

/** A cor de um ícone da asa: a exclusiva dele nos temas coloridos, creme nos outros e no alto contraste. */
internal fun corDoIconeDaAsa(tipo: String): Int =
    if (br.paulo.tvlauncher.settings.SystemLook.atual.iconeColorido && !Estilo.altoContraste)
        br.paulo.tvlauncher.settings.IconPalette.cor(tipo) else br.paulo.tvlauncher.DesignTokens.CREAM

/**
 * O que a Ilha mostra com o foco em [v] (um item da faixa de cima): o texto que a asa escondeu. Clima = a linha da
 * chuva; data = a data por extenso; botões só de ícone = o nome deles; o resto = os textos de dentro, juntos.
 */
internal fun MainActivity.detalheDoFoco(v: View): String {
    fun dentro(alvo: View) = generateSequence(alvo as View?) { it.parent as? View }.any { it === v }
    // Pela temperatura, não pela linha da chuva (que já saiu da asa e fez a Ilha mostrar só "23°", Sala v480148).
    // Sem linha de chuva, a Ilha mostra a máxima e a mínima do dia.
    if (dentro(climaViews.txtTemp)) return climaViews.txtChuva.text?.toString()?.takeIf { it.isNotBlank() }
        ?: listOf(climaViews.txtMax.text, climaViews.txtMin.text).map { it?.toString().orEmpty() }.filter { it.any(Char::isDigit) }.joinToString("   ")
            .ifEmpty { climaViews.txtTemp.text.toString() }
    // Dia da semana curto ("Seg., 30 de novembro"; Paulo 30/11/2026): por extenso não cabia parado no vão entre as asas.
    if (v.getTag(R.id.tag_asa_data) == true) return android.text.format.DateFormat.format(
        android.text.format.DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEMMMMd"), System.currentTimeMillis()).toString()
            .replaceFirstChar { it.titlecase(resources.configuration.locales[0]) }
    if (dentro(pilulas.txtCotacao)) return pilulas.txtCotacao.text.toString()
    val textos = mutableListOf<String>()
    fun juntar(f: View) {
        if (f is TextView) f.text?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "·" && it != "…" }?.let { textos += it }
        if (f is ViewGroup) for (i in 0 until f.childCount) juntar(f.getChildAt(i))
    }
    juntar(v)
    return textos.joinToString(" · ").ifEmpty { v.contentDescription?.toString().orEmpty() }
}

/** Cotação: uma moeda com o cifrão, no traço dos ícones de linha (as setas ⇄ pareciam um botão sem rótulo, Sala 30/11). */
internal class CambioGlyph(private val cor: Int) : Drawable() {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND; color = cor
    }
    override fun draw(c: android.graphics.Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()).toFloat()
        val x = b.exactCenterX() - s / 2; val y = b.exactCenterY() - s / 2
        fun px(f: Float) = x + s * f
        fun py(f: Float) = y + s * f
        p.strokeWidth = s * 0.09f
        c.drawCircle(px(0.5f), py(0.5f), s * 0.42f, p)
        t.textSize = s * 0.56f
        c.drawText("$", px(0.5f), py(0.5f) - (t.ascent() + t.descent()) / 2, t)
    }
    private val t = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = cor; textAlign = android.graphics.Paint.Align.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    override fun setAlpha(a: Int) { p.alpha = a; t.alpha = a }
    override fun setColorFilter(f: android.graphics.ColorFilter?) { p.colorFilter = f; t.colorFilter = f }
    @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}
