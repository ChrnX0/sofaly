package br.paulo.tvlauncher.home

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import android.view.View
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.home.StripLayer.Companion.DESC_MAX
import br.paulo.tvlauncher.home.StripLayer.Companion.ROLA_DP_S
import br.paulo.tvlauncher.home.StripLayer.Companion.ROLA_ESPERA
import br.paulo.tvlauncher.resources.R

// A descrição da linha do mundo (StripLayer): o texto fixo ou vivo do mundo e o estado que anda quando não cabe.
// Os campos (rolagem, tarefas, card em foco) ficam na StripLayer: extensão não guarda estado.

internal fun StripLayer.escreverDesc(c: HomeCruz.Categoria) {
    catDesc = c
    if (System.currentTimeMillis() < avisoAte) return
    val fixa = fixa(c.cat)
    val itens = c.itens.map { StripHome.Itens(it.id, it.nome, it.sub, it.situacao) }
    val viva = if (opcoes.desc != StripHome.Desc.LIVE) null
        else if (focadaDesc) itens.getOrNull(selDesc)?.let { StripHome.doCard(it) }
        else StripHome.viva(c.cat, itens) { n -> context.getString(R.string.strip_apps_count, n) }
    val t = viva ?: fixa
    val sb = SpannableStringBuilder()
    for ((p, negrito) in StripHome.partes(t)) {
        val ini = sb.length
        sb.append(p)
        if (negrito) {
            sb.setSpan(TypefaceSpan(forte), ini, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(DesignTokens.CREAM), ini, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else {
            // os " · " entre as partes do estado ficam mais apagados que o texto
            var k = p.indexOf('·')
            while (k >= 0) { sb.setSpan(ForegroundColorSpan(pontoApagado), ini + k, ini + k + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); k = p.indexOf('·', k + 1) }
        }
    }
    val cabe = (largura() - margem - StripHome.MARGEM - StripHome.ICONE - 40f - nome.paint.measureText(c.nome) / dm.density)
        .coerceIn(120f, DESC_MAX)
    desc.maxWidth = dpi(cabe)
    if (desc.text.toString() != sb.toString()) { desc.text = sb; rolar() }
    val vazio = sb.isEmpty()
    barrinha.visibility = if (vazio) View.GONE else View.VISIBLE
}


internal fun StripLayer.pararRolagem() {
    removeCallbacks(tarefaRolar); removeCallbacks(tarefaVoltar)
    rolagem?.cancel(); rolagem = null
    // O desaparece/aparece da volta ao começo tem ação final que agenda a próxima rolagem: cancelar também, senão ela
    // chega depois de uma parada e de um rearme e põe dois animadores a andar o mesmo texto.
    desc.animate().cancel(); desc.alpha = 1f
    desc.scrollTo(0, 0)
}

/** Janela por cima da HOME: a descrição para onde está, sem voltar ao começo. */
internal fun StripLayer.pausarRolagem() {
    removeCallbacks(tarefaRolar); removeCallbacks(tarefaVoltar)
    rolagem?.pause()
}

/** A janela fechou: segue do ponto em que parou (no meio, no fim ou ainda no começo). */
internal fun StripLayer.retomarRolagem() {
    if (semAnimacao() || nivel == MovimentoAdaptativo.Nivel.PARADO) return
    val r = rolagem
    if (r != null && r.isStarted) { if (r.isPaused) r.resume(); return }
    removeCallbacks(tarefaRolar); removeCallbacks(tarefaVoltar)
    postDelayed(if (desc.scrollX > 0) tarefaVoltar else tarefaRolar, ROLA_ESPERA)
}

/** Quanto do estado passa da largura dele (px); 0 = cabe. */
internal fun StripLayer.sobraDoTexto(): Int {
    val l = desc.layout ?: return 0
    val visivel = desc.width - desc.totalPaddingLeft - desc.totalPaddingRight
    return if (visivel <= 0) 0 else (kotlin.math.ceil(l.getLineWidth(0).toDouble()).toInt() - visivel).coerceAtLeast(0)
}

/** Texto novo: volta ao começo e, se não cabe, anda depois de [ROLA_ESPERA]. Sem movimento (PARADO), fica parado. */
internal fun StripLayer.rolar() {
    pararRolagem()
    if (!naFrente() || semAnimacao() || nivel == MovimentoAdaptativo.Nivel.PARADO) return   // coberta: retomarRolagem arma ao fechar
    postDelayed(tarefaRolar, ROLA_ESPERA)
}

internal fun StripLayer.andarTexto() {
    removeCallbacks(tarefaRolar)
    val sobra = sobraDoTexto()
    if (sobra <= dpi(2f) || !isShown || !naFrente() || semAnimacao() || nivel == MovimentoAdaptativo.Nivel.PARADO) return
    rolagem?.cancel()
    val ms = maxOf(1500L, (sobra / dm.density / ROLA_DP_S * 1000f).toLong())
    rolagem = android.animation.ValueAnimator.ofInt(0, sobra).apply {
        duration = ms
        interpolator = android.view.animation.LinearInterpolator()
        addUpdateListener { desc.scrollTo(it.animatedValue as Int, 0) }
        addListener(object : android.animation.AnimatorListenerAdapter() {
            private var cancelada = false
            override fun onAnimationCancel(a: android.animation.Animator) { cancelada = true }
            override fun onAnimationEnd(a: android.animation.Animator) {
                if (cancelada) return
                // parado no fim, some, volta ao começo, aparece, espera e anda de novo
                postDelayed(tarefaVoltar, ROLA_ESPERA)
            }
        })
        start()
    }
}

internal fun StripLayer.fixa(k: CruzLogica.Categoria): String = context.getString(when (k) {
    CruzLogica.Categoria.ASSISTIR -> R.string.strip_desc_watch
    CruzLogica.Categoria.OUVIR -> R.string.strip_desc_listen
    CruzLogica.Categoria.JOGAR -> R.string.strip_desc_play
    CruzLogica.Categoria.APLICATIVOS -> R.string.strip_desc_apps
    CruzLogica.Categoria.FERRAMENTAS -> R.string.strip_desc_tools
    CruzLogica.Categoria.CONTINUAR -> R.string.cruz_continuar
})
