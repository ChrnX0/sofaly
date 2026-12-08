package br.paulo.tvlauncher.home

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.MainActivity.Companion.ALTURA_TOPO
import br.paulo.tvlauncher.screensaver.RelogioTela

private const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT

/**
 * Gaveta da Ilha (os chips dos itens vivos embaixo da pílula): montar, abrir, fechar, recolher e restaurar os chips.
 * Saiu de HomeIsland.kt na refatoração G (08/12/2026), sem mudar o comportamento.
 */

/**
 * Ilha selecionável (Paulo escolheu em 01/12/2026, prévia https://claude.ai/artifact/9Rzok6t6euFAGADbQZRZK2; no lugar do
 * balão do foco, que ele recusou: "onde isso é inteligente?"). Os itens vivos (tocando agora, despertador, timer e os
 * avisos) saem da asa da esquerda e moram numa gaveta presa embaixo da ilha, sempre no centro. Parada, a ilha mostra a
 * hora e o evento da vez. Com o foco nela, a gaveta desce com a data e um chip por item: os chips SÃO as pílulas de
 * sempre (OK pausa, abre os despertadores, cancela o timer). ◀ ▶ andam entre os chips e, passando da ponta, vão para a
 * asa. Sem item vivo a ilha não pega foco (o ▲ vai direto para as asas).
 */
internal fun MainActivity.montarGaveta(pilula: View) {
    val palco = pilula.parent as? View ?: return
    val raiz = palco.parent as? ViewGroup ?: return
    val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    for (c in listOf<View>(tocando.capsula, pilulas.avisos)) {
        (c.parent as? ViewGroup)?.removeView(c)
        c.background = null
        chips.addView(c, LinearLayout.LayoutParams(WRAP, dp(ALTURA_TOPO)))
    }
    // Texto de aviso longo ("Playon vence em 3 dias", aniversário com nome e idade) não estica o chip sem fim.
    limitarTextos(pilulas.avisos, dp(GAVETA_TEXTO_MAX))
    // Muitos itens (música, alarme, timer, contagem...) não cabem: a fileira rola, e o chip em foco entra na tela
    // (Revisão do #829: sem isto os últimos chips ficavam com largura 0 e o foco parava num chip invisível).
    val rolo = android.widget.HorizontalScrollView(this).apply {
        // O HorizontalScrollView nasce focável e, com ele no caminho, [chipsVivos] devolvia o rolo no lugar dos chips
        // (Revisão do #832): a ilha pegava foco sem item vivo e o ▲ até o chip se perdia. Quem foca é o chip.
        isFocusable = false
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(24))
        clipToPadding = false
        addView(chips, ViewGroup.LayoutParams(WRAP, WRAP))
    }
    val padrao = android.text.format.DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEMMMMd")
    val data = RelogioTela(this, data = true).apply {
        format12Hour = padrao; format24Hour = padrao
        textSize = Estilo.Leitura.DICA
        setTextColor(textoClaro); typeface = fonteUi; includeFontPadding = false
    }
    val gaveta = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        // Sem contorno (Paulo, 01/12/2026: "feia com esses contornos estranhos"): o vidro mais fechado e uma sombra.
        background = Estilo.fundo(this@montarGaveta, GAVETA_VIDRO, 24)
        elevation = dp(8).toFloat()
        setPaddingRelative(dp(8), dp(8), dp(8), dp(2))
        visibility = View.GONE
        // Fechada, nenhum chip recebe o foco (a busca de foco do Android acharia os que estão VISIBLE dentro dela).
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        addView(data, LinearLayout.LayoutParams(WRAP, WRAP))
        addView(rolo, LinearLayout.LayoutParams(WRAP, WRAP))
    }
    // Margens iguais dos dois lados: a gaveta segue no centro e nunca encosta nas bordas da tela.
    raiz.addView(gaveta, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
        topMargin = ((palco.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin ?: 0) + dp(46)
        marginStart = dp(GAVETA_MARGEM); marginEnd = dp(GAVETA_MARGEM)
    })
    ilha.gaveta = gaveta
    pilula.setOnFocusChangeListener { _, tem -> if (tem) abrirGaveta(null) }
    // O foco saiu da gaveta (para a asa, para os cards): ela sobe e a ilha volta a ser só hora e evento.
    ouvintesJanela.focus { _, novo ->
        if (novo != null && novo !== pilula && !naGaveta(novo)) fecharGaveta()
        else if (novo != null && naGaveta(novo)) recolherChips(gaveta, novo)
    }
    atualizarFocoDaIlha()
}

/** Guarda como o chip era antes de virar só ícone, para voltar ao que era (textos, folgas e medida mínima). */
private class ChipGuardado(
    val textos: List<Pair<TextView, Int>>, val padIni: Int, val padFim: Int, val minLarg: Int,
    val ultimo: View?, val margemFim: Int,
)
private val chipsGuardados = java.util.WeakHashMap<View, ChipGuardado>()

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
    if (c in chipsGuardados) return
    val ctx = c.context
    val textos = textosDe(c).map { it to it.visibility }
    val ultimo = (c as? ViewGroup)?.let { g -> (0 until g.childCount).map { g.getChildAt(it) }.lastOrNull { it.visibility != View.GONE } }
    chipsGuardados[c] = ChipGuardado(textos, c.paddingStart, c.paddingEnd, c.minimumWidth, ultimo,
        (ultimo?.layoutParams as? ViewGroup.MarginLayoutParams)?.marginEnd ?: 0)
    for ((t, _) in textos) t.visibility = View.GONE
    // Só o ícone: folga igual dos dois lados e sem a folga do fim, como as pílulas das asas (compactarSoIcone).
    c.setPaddingRelative(Estilo.dp(ctx, 10), 0, Estilo.dp(ctx, 10), 0)
    c.minimumWidth = Estilo.dp(ctx, 40)
    if (ultimo != null) (ultimo.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.marginEnd = 0; ultimo.layoutParams = it }
}

private fun restaurarChip(c: View) {
    val g = chipsGuardados.remove(c) ?: return
    for ((t, vis) in g.textos) t.visibility = vis
    c.setPaddingRelative(g.padIni, c.paddingTop, g.padFim, c.paddingBottom)
    c.minimumWidth = g.minLarg
    g.ultimo?.let { u -> (u.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.marginEnd = g.margemFim; u.layoutParams = it } }
}

private fun limitarTextos(g: ViewGroup, max: Int) {
    for (i in 0 until g.childCount) when (val f = g.getChildAt(i)) {
        is TextView -> { f.maxWidth = max; f.isSingleLine = true; f.ellipsize = TextUtils.TruncateAt.END }
        is ViewGroup -> limitarTextos(f, max)
    }
}

/** Fechada ou fechando: o fade de fechar ainda está VISIBLE, mas já bloqueou o foco dos chips (Revisão do #829). */
private fun gavetaFechada(g: View): Boolean =
    g.visibility != View.VISIBLE || (g as? ViewGroup)?.descendantFocusability == ViewGroup.FOCUS_BLOCK_DESCENDANTS

internal fun MainActivity.naGaveta(v: View): Boolean {
    val g = ilha.gaveta ?: return false
    return generateSequence(v) { it.parent as? View }.any { it === g }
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

/** Abre a gaveta e põe o foco em [alvo] (um chip dela) ou no primeiro chip. */
internal fun MainActivity.abrirGaveta(alvo: View?) {
    val g = ilha.gaveta ?: return
    val chips = chipsVivos(g)
    if (chips.isEmpty()) { atualizarFocoDaIlha(); return }
    if (gavetaFechada(g)) {
        ui.removeCallbacks(tarefasIlha.encolhe); ilha.dica?.animate()?.cancel(); ilha.dica?.alpha = 0f
        g.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        g.visibility = View.VISIBLE
        g.animate().cancel()
        if (semAnimacoes()) { g.alpha = 1f; g.translationY = 0f }
        else {
            // Reabrindo no meio do fade de fechar, a animação parte de onde está (sem piscar).
            if (g.alpha == 1f) { g.alpha = 0f; g.translationY = -dp(8).toFloat() }
            g.animate().alpha(1f).translationY(0f).setDuration(br.paulo.tvlauncher.DesignTokens.MS_FAST).setInterpolator(Estilo.curva()).start()
        }
    }
    val destino = alvo?.takeIf { it in chips } ?: chips.first()
    g.post {
        if (gavetaFechada(g)) return@post
        if (!destino.hasFocus()) destino.requestFocus()
        // Aberta, a ilha não é mais um destino (▲ num chip não volta para ela). Só DEPOIS de o chip ter o foco: tirar o
        // focável da pílula ainda focada faz o Android limpar o foco e mandá-lo para a 1ª view focável da tela, e a
        // gaveta fechava na hora (Revisão do #829: vindo da asa com ◀ ▶ a gaveta piscava e fechava).
        if (destino.hasFocus()) ilha.pilula?.isFocusable = false
    }
}

internal fun MainActivity.fecharGaveta() {
    val g = ilha.gaveta ?: return
    if (gavetaFechada(g)) return
    g.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    restaurarChips(g)
    g.animate().cancel()
    if (semAnimacoes()) g.visibility = View.GONE
    else g.animate().alpha(0f).translationY(-dp(8).toFloat()).setDuration(br.paulo.tvlauncher.DesignTokens.MS_FAST)
        .withEndAction { g.visibility = View.GONE }.start()
    atualizarFocoDaIlha()
}

/** A ilha pega foco só fechada e com algum item vivo; aberta sem item (o timer acabou), ela fecha. */
internal fun MainActivity.atualizarFocoDaIlha() {
    val g = ilha.gaveta ?: return
    val p = ilha.pilula ?: return
    // A pílula com o foco não perde o focável aqui (o Android jogaria o foco longe); [abrirGaveta] tira depois.
    if (p.hasFocus()) return
    val tem = chipsVivos(g).isNotEmpty()
    val focavel = tem && gavetaFechada(g)
    if (p.isFocusable != focavel) p.isFocusable = focavel
    if (!tem && !gavetaFechada(g) && !g.hasFocus()) fecharGaveta()
}

/** ▲ saindo da cruz com um evento na ilha: o chip dele (a gaveta abre antes, senão o chip não aceita o foco). */
internal fun MainActivity.focarBotaoDaIlha(b: View) {
    if (ilha.gaveta != null && naGaveta(b)) abrirGaveta(b) else b.requestFocus()
}

/** Gaveta da ilha: o vidro da ilha mais fechado (ela está em foco), sem contorno. */
private const val GAVETA_VIDRO = 0xF0222222.toInt()
/** Até onde a gaveta vai (dp de cada lado da tela de 960) e o máximo de um texto de aviso num chip. */
private const val GAVETA_MARGEM = 160
private const val GAVETA_TEXTO_MAX = 240
