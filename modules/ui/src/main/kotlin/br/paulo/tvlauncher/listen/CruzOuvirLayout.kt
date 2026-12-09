package br.paulo.tvlauncher.listen

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout.LayoutParams
import android.widget.ImageView
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.home.CrossRhythm
import br.paulo.tvlauncher.home.CrossMeasures
import br.paulo.tvlauncher.home.MolaViews
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.ALFA_COLUNA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.BARRA_ALFA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.BARRA_ESCALA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.BARRA_SALTO
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.BARRA_VAO
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.BARRA_X
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.BARRA_Y
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.CAPA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.CAT
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.CAT_DIREITA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.CAT_ESQUERDA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.COLUNA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.ESCALA_PEQUENO
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.LARGURA_ITEM
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.LINHA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.NOME_SOBRA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.ONDA_MAX_MS
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.ONDA_MS
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.PASSO_CATS
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.PASSO_COLUNA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.ROTULO_VAO
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.ROTULO_Y
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.SUB_SOBRA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.TELA_L
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.VAO_CIMA
import br.paulo.tvlauncher.listen.CruzOuvir.Companion.VAO_ESCOLHIDO

// Onde cada prateleira e cada item da cruz de Ouvir ([CruzOuvir]) ficam: posicionar (cruz e jeito Barra) e recolher.
// Saiu de CruzOuvir.kt (fase 5 da refatoração G, 09/12/2026) sem mudar comportamento.

/** As views da prateleira [j], criadas na 1ª vez que ela aparece (recolhidas no ícone dela, invisíveis). */
internal fun CruzOuvir.garantirItens(j: Int): List<CruzOuvir.ItemView> {
    val p = prats[j]
    viewsItem[p.id]?.let { return it }
    val vs = p.itens.map { item ->
        criarItem().also { v ->
            preencher(v, item)
            addView(v.raiz, indexOfChild(cartao), LayoutParams(dpi(LARGURA_ITEM), dpi(CAPA + SUB_SOBRA + NOME_SOBRA)))
            if (barra) mola.mover(v.raiz, dp(BARRA_X), dp(BARRA_Y - CAPA / 2f + (j - cat) * BARRA_SALTO), 0f, BARRA_ESCALA, animar = false)
            else {
                val cx = cxPrateleira(j - cat)
                mola.mover(v.raiz, dp(cx - CAPA * ESCALA_PEQUENO / 2f), dp(LINHA - CAPA / 2f), 0f, ESCALA_PEQUENO, animar = false)
            }
        }
    }
    viewsItem[p.id] = vs
    return vs
}

internal fun CruzOuvir.cxPrateleira(k: Int): Float = when {
    k == 0 -> COLUNA
    k < 0 -> CAT_ESQUERDA + (k + 1) * PASSO_CATS
    else -> CAT_DIREITA + (k - 1) * PASSO_CATS
}

internal fun CruzOuvir.onda(distancia: Int) = minOf(distancia * ONDA_MS, ONDA_MAX_MS)

/** Põe cada view no lugar do estado atual (animado ou de uma vez). */
internal fun CruzOuvir.posicionar(animar: Boolean) {
    if (barra) { posicionarBarra(animar); return }
    val focada = hasFocus() || isFocused
    val semMovimento = MolaViews.semAnimacao(this)
    val p = prats.getOrNull(cat)
    rotulo.text = p?.nome?.replace("\n", " · ").orEmpty()   // régua 22/11/2026: sem maiúsculas   // nome em 2 linhas ("Sua turma\n0 online") vira uma linha no título
    posicao.text = p?.takeIf { it.itens.size > 1 }?.let { context.getString(R.string.cruz_posicao, indiceSel(it) + 1, it.itens.size) }.orEmpty()
    // Sem item acima do escolhido, o nome da prateleira desce para junto dele (pente fino 19/11/2026: ficava um vão
    // grande entre "RECENTES" e o 1º item). Com item acima, volta ao lugar de sempre, acima do vizinho.
    val semCima = p == null || indiceSel(p) == 0
    // Ritmos novos (teste 100%, 24/11/2026): ROTULO_Y caía em cima do vizinho de cima ("Jogados por último" sobre
    // "Play Games"). Igual à tela inicial (HomeCruz.posicionarRotulo): lugar FIXO, 12 dp acima do lugar do vizinho.
    val yRotulo = if (CrossRhythm.atual == CrossRhythm.BEFORE) dp(if (semCima) LINHA - CAPA / 2f - ROTULO_VAO else ROTULO_Y)
        else dp(LINHA - VAO_CIMA - CAPA * ESCALA_PEQUENO / 2f - CrossMeasures.ROTULO_VAO) - (if (cabecalho.height > 0) cabecalho.height.toFloat() else dp(30f))
    mola.mover(cabecalho, dp(COLUNA - CAPA / 2f), yRotulo, 1f, 1f, animar, amortece = amortece)
    mostrarCartao(animar)
    for ((j, v) in viewsCat.withIndex()) {
        val k = j - cat
        val cx = cxPrateleira(k)
        val visivel = k != 0 && cx > 30f && cx < TELA_L - 40f
        mola.mover(v, dp(cx - 75f), dp(LINHA - CAT / 2f), if (visivel) 1f else 0f, 1f, animar, onda(kotlin.math.abs(k)), amortece = amortece)
        // Vizinhos parados (Paulo, 30/11/2026, "a+b"): só o ícone em foco faz o gesto, e descansa 30 s entre um e outro.
        // Antes os 4 vizinhos mais próximos também animavam, em revezamento: Rádio parada redesenhava ~22 vezes/s.
        ((v as? ViewGroup)?.getChildAt(0) as? ImageView)?.drawable.let { it as? IconeOuvir }?.animar(false)
    }
    if (p != null) garantirItens(cat)
    for ((j, pr) in prats.withIndex()) {
        val lista = viewsItem[pr.id] ?: continue
        val k = j - cat
        val s = indiceSel(pr)
        val extra = lista.getOrNull(s)?.takeIf { k == 0 }?.let {
            val sub = if (it.sub.visibility == View.VISIBLE) (it.linhas - 1).coerceAtLeast(0) * it.sub.lineHeight else 0
            (sub + (it.linhasNome - 1).coerceAtLeast(0) * it.nome.lineHeight) / dm.density
        } ?: 0f
        for ((i, iv) in lista.withIndex()) {
            val rel = i - s
            val ic = iv.capa.icone as? IconeOuvir
            if (k != 0) {
                // prateleira fora de foco: os itens se recolhem no ícone dela e somem
                val cx = cxPrateleira(k)
                esconder(iv, dp(cx - CAPA * ESCALA_PEQUENO / 2f), dp(LINHA - CAPA / 2f), animar, onda(kotlin.math.abs(rel)))
                ic?.animar(false)
                continue
            }
            val cy = when {
                rel == 0 -> LINHA
                rel < 0 -> LINHA - VAO_CIMA + (rel + 1) * PASSO_COLUNA
                else -> LINHA + VAO_ESCOLHIDO + extra + (rel - 1) * PASSO_COLUNA
            }
            val alfa = if (rel == 0) (if (focada) 1f else CrossMeasures.ALFA_ESCOLHIDO_FORA) else ALFA_COLUNA[rel] ?: 0f
            val escala = if (rel == 0) 1f else ESCALA_PEQUENO
            val x = if (rel == 0) COLUNA - CAPA / 2f else COLUNA - CAPA * ESCALA_PEQUENO / 2f
            if (alfa == 0f) { esconder(iv, dp(x), dp(cy - CAPA / 2f), animar, onda(kotlin.math.abs(rel)), escala); ic?.animar(false); continue }
            mola.mover(iv.raiz, dp(x), dp(cy - CAPA / 2f), alfa, escala, animar, onda(kotlin.math.abs(rel)), amortece = amortece)
            iv.ponto.alpha = if (rel == 0 && focada) 1f else 0f
            iv.sub.alpha = if (rel == 0) 1f else 0f
            ic?.animar(rel == 0 && focada && !semMovimento)
            // a capa só é baixada quando o item aparece (uma lista de 60 rádios não baixa 60 logos de uma vez)
            iv.item?.let { if (it.icone == null && it.imagem == null) iv.capa.carregar(it.capa) }
        }
    }
}

/**
 * Jeito Barra: o escolhido no começo da fileira, em tamanho cheio; os seguintes menores à direita; os de antes saem
 * pela esquerda. As outras prateleiras ficam guardadas acima/abaixo, invisíveis, e entram deslizando no ▲ ▼.
 */
internal fun CruzOuvir.posicionarBarra(animar: Boolean) {
    val focada = hasFocus() || isFocused
    val semMovimento = MolaViews.semAnimacao(this)
    val p = prats.getOrNull(cat)
    mostrarCartao(animar)
    for (v in viewsCat) { v.alpha = 0f; v.visibility = View.INVISIBLE }
    if (p != null) garantirItens(cat)
    val atual = itemAtual()
    barraGrupo?.text = p?.nome?.replace("\n", " · ").orEmpty()
    barraNome?.text = atual?.nome?.replace("\n", " ").orEmpty()
    barraSub?.let { t ->
        val sub = atual?.sub?.replace("\n", " ·\u00A0").orEmpty()
        t.text = sub; t.visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
    }
    barraBloco?.alpha = if (focada) 1f else CrossMeasures.ALFA_ESCOLHIDO_FORA
    val passo = CAPA * BARRA_ESCALA + BARRA_VAO
    for ((j, pr) in prats.withIndex()) {
        val lista = viewsItem[pr.id] ?: continue
        val k = j - cat
        val s = indiceSel(pr)
        for ((i, iv) in lista.withIndex()) {
            val rel = i - s
            val ic = iv.capa.icone as? IconeOuvir
            val x = when {
                rel == 0 -> BARRA_X
                rel > 0 -> BARRA_X + CAPA + BARRA_VAO + (rel - 1) * passo
                else -> BARRA_X + rel * passo
            }
            val y = BARRA_Y - CAPA / 2f + k * BARRA_SALTO
            val escala = if (rel == 0) 1f else BARRA_ESCALA
            val visivel = k == 0 && rel >= 0 && x < TELA_L
            if (!visivel) { esconder(iv, dp(x), dp(y), animar, onda(kotlin.math.abs(rel)), escala); ic?.animar(false); continue }
            val alfa = if (rel == 0) (if (focada) 1f else CrossMeasures.ALFA_ESCOLHIDO_FORA) else BARRA_ALFA
            mola.mover(iv.raiz, dp(x), dp(y), alfa, escala, animar, onda(rel), amortece = amortece)
            iv.ponto.alpha = 0f
            ic?.animar(rel == 0 && focada && !semMovimento)
            iv.item?.let { if (it.icone == null && it.imagem == null) iv.capa.carregar(it.capa) }
        }
    }
}

/** Item que não aparece: anda até o lugar dele invisível e, já invisível, sai do layout (GONE: não mede nem desenha). */
internal fun CruzOuvir.esconder(iv: CruzOuvir.ItemView, x: Float, y: Float, animar: Boolean, atraso: Long, escala: Float = ESCALA_PEQUENO) {
    val r = iv.raiz
    if (r.visibility == View.GONE) return
    if (r.visibility == View.INVISIBLE && r.alpha == 0f) { r.visibility = View.GONE; return }
    mola.mover(r, x, y, 0f, escala, animar, atraso, amortece = amortece)
}
