package br.paulo.tvlauncher.home

import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R

/**
 * Os chips da gaveta da Ilha ([montarGaveta]): achar os que estão de pé, recolher os que não estão em foco para só o
 * ícone, devolver cada um ao que era e limitar o texto de aviso. Saiu de HomeIslandDrawer.kt em 14/12/2026 sem mudar nada.
 */

/** Guarda como o chip era antes de virar só ícone, para voltar ao que era (textos, folgas e medida mínima). */
private class ChipGuardado(
    val textos: List<Pair<TextView, Int>>, val padIni: Int, val padFim: Int, val minLarg: Int,
    val ultimo: View?, val margemFim: Int,
)
/**
 * Guardado no próprio chip (tag), não numa lista global: o [ChipGuardado] segura os textos, que seguram o chip e a HOME
 * inteira, então um WeakHashMap<chip, guardado> nunca soltava a HOME refeita com a gaveta aberta (24/12/2026; o mesmo
 * engano do VozFoco em 20/11).
 */
private var View.guardado: ChipGuardado?
    get() = getTag(R.id.ilha_chip_guardado) as? ChipGuardado
    set(v) = setTag(R.id.ilha_chip_guardado, v)

private fun textosDe(v: View, saida: MutableList<TextView> = ArrayList()): List<TextView> {
    if (v is TextView) saida += v
    if (v is ViewGroup) for (i in 0 until v.childCount) textosDe(v.getChildAt(i), saida)
    return saida
}

/**
 * Ilha híbrida (Paulo, 01/12/2026: "a ilha e a faixa se integram"; sem dica de teclas): na gaveta só o chip em foco mostra
 * o texto inteiro; os outros ficam só com o ícone, e quem olha vê o que há ali sem ler uma linha de ajuda. [foco] é a view
 * com o foco (um chip ou algo dentro dele). Fechando a gaveta, tudo volta ao que era ([restaurarChips]).
 */
internal fun recolherChips(g: ViewGroup, foco: View) {
    val chips = chipsVivos(g)
    val doFoco = chips.firstOrNull { c -> generateSequence(foco) { it.parent as? View }.any { it === c } }
    for (c in chips) {
        if (c === doFoco) restaurarChip(c) else recolherChip(c)
    }
}

internal fun restaurarChips(g: ViewGroup) {
    for (i in 0 until g.childCount) restaurarArvore(g.getChildAt(i))
}

private fun restaurarArvore(v: View) {
    restaurarChip(v)
    if (v is ViewGroup) for (i in 0 until v.childCount) restaurarArvore(v.getChildAt(i))
}

private fun recolherChip(c: View) {
    if (c.guardado != null) return
    val ctx = c.context
    val textos = textosDe(c).map { it to it.visibility }
    val ultimo = (c as? ViewGroup)?.let { g -> (0 until g.childCount).map { g.getChildAt(it) }.lastOrNull { it.visibility != View.GONE } }
    c.guardado = ChipGuardado(textos, c.paddingStart, c.paddingEnd, c.minimumWidth, ultimo,
        (ultimo?.layoutParams as? ViewGroup.MarginLayoutParams)?.marginEnd ?: 0)
    for ((t, _) in textos) t.visibility = View.GONE
    // Só o ícone: folga igual dos dois lados e sem a folga do fim, como as pílulas das asas (compactarSoIcone).
    c.setPaddingRelative(Estilo.dp(ctx, 10), 0, Estilo.dp(ctx, 10), 0)
    c.minimumWidth = Estilo.dp(ctx, 40)
    if (ultimo != null) (ultimo.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.marginEnd = 0; ultimo.layoutParams = it }
}

private fun restaurarChip(c: View) {
    val g = c.guardado ?: return
    c.guardado = null
    for ((t, vis) in g.textos) t.visibility = vis
    c.setPaddingRelative(g.padIni, c.paddingTop, g.padFim, c.paddingBottom)
    c.minimumWidth = g.minLarg
    g.ultimo?.let { u -> (u.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.marginEnd = g.margemFim; u.layoutParams = it } }
}

internal fun limitarTextos(g: ViewGroup, max: Int) {
    for (i in 0 until g.childCount) when (val f = g.getChildAt(i)) {
        is TextView -> { f.maxWidth = max; f.isSingleLine = true; f.ellipsize = TextUtils.TruncateAt.END }
        is ViewGroup -> limitarTextos(f, max)
    }
}

/** Os chips que estão de pé (pílulas focáveis e visíveis, sem contar a própria gaveta, que pode estar fechada). */
internal fun chipsVivos(g: ViewGroup): List<View> {
    val r = ArrayList<View>()
    fun andar(v: View) {
        if (v.visibility != View.VISIBLE) return
        // O rolo (HorizontalScrollView) é só o trilho dos chips: nunca conta como chip, mesmo se algum dia ficar focável.
        if (v !== g && v.isFocusable && v !is android.widget.HorizontalScrollView) { r += v; return }
        if (v is ViewGroup) for (i in 0 until v.childCount) andar(v.getChildAt(i))
    }
    for (i in 0 until g.childCount) andar(g.getChildAt(i))
    return r
}
