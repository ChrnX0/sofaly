package br.paulo.tvlauncher.home

import android.graphics.drawable.GradientDrawable
import android.view.View
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.home.StripLayer.Companion.BRILHO_BRANCO
import br.paulo.tvlauncher.home.StripLayer.Companion.BRILHO_ESCURO
import br.paulo.tvlauncher.home.StripLayer.Companion.SO_ICONE
import br.paulo.tvlauncher.home.StripLayer.Companion.SO_OUTROS
import br.paulo.tvlauncher.home.StripLayer.Companion.TRACO_DE_UMA_COR

// A aparência de cada card da barra única ([StripLayer]): placa, borda, tinta e animação do ícone.
// Saiu de StripLayer.kt (fase 5 da refatoração G) sem mudar comportamento.

/**
 * "Só o escolhido" (Projectivy, layout minimalista): o card em foco tem a placa e a arte; os outros ficam só o ícone,
 * menor e mais apagado, sem placa. Troca na hora o que aparece e devolve a escala (quem chama anima).
 */
internal fun StripLayer.soEscolhido(k: StripLayer.Card, escolhido: Boolean): Float {
    val arte = escolhido && (k.temBanner || k.conteudo)
    k.fundo.alpha = if (escolhido) 255 else 0
    k.banner.visibility = if (arte) View.VISIBLE else View.GONE
    k.proprio.visibility = if (arte) View.INVISIBLE else View.VISIBLE
    k.rotulo?.visibility = if (escolhido) View.VISIBLE else View.GONE
    k.proprio.alpha = if (escolhido) 1f else 0.7f
    // sem placa, o ícone sozinho fica do tamanho de um logo (na placa ele divide o card com o nome)
    val ic = if (escolhido) 1f else SO_ICONE
    k.icone.scaleX = ic; k.icone.scaleY = ic
    return if (escolhido) 1f else SO_OUTROS
}

/** Cor da placa de um card nosso ([own]); [aceso] = escolhido com o foco na linha (o vidro claro clareia um pouco). */
internal fun StripLayer.placaPropria(own: StripHome.Own?, aceso: Boolean): Int = when (own) {
    StripHome.Own.GLASS -> android.graphics.Color.argb(if (aceso) 66 else 40, 255, 255, 255)
    StripHome.Own.DARK -> (DesignTokens.NIGHT and 0x00FFFFFF) or (150 shl 24)
    else -> DesignTokens.PAPER
}

/**
 * Card nosso. A placa: o vidro claro clareia no escolhido; com a personalidade "Brilho da cor" o card em foco acende
 * na cor do item (fundo e borda). O ícone: cada um na cor dele (a cruz era assim: "a cor é de cada ícone, sempre");
 * só na placa BRANCA o traço claro da Linha/Símbolo leva tinta escura, senão some (o escolhido na cor da marca).
 * No "só o escolhido" os outros ficam sem placa, sobre a foto: aí o traço volta ao dele.
 * Por que não tingir mais no vidro (25/11/2026): a tinta única deixou todos os ícones laranja e iguais (Paulo:
 * "senti falta de personalidade").
 */
internal fun StripLayer.tingir(k: StripLayer.Card, escolhido: Boolean, focada: Boolean) {
    val own = k.own ?: return
    val aceso = escolhido && focada
    // Pele do tema (Vidro colorido de fábrica): a placa e o fio são os das Fileiras e o ícone já vem na cor dele; o foco
    // é a borda creme por cima ([anel]), então a placa não muda no foco.
    k.tema?.let { t ->
        k.fundo.setColor(t.placa ?: placaPropria(own, false))
        bordaPropria(k.fundo, own, null, t.borda)
        if (k.icone.layerType != View.LAYER_TYPE_NONE) k.icone.setLayerType(View.LAYER_TYPE_NONE, null)
        return
    }
    val cor = corDoItem(k)
    val brilha = aceso && cor != null && opcoesDesenhadas?.mood == StripHome.Mood.GLOW
    k.fundo.setColor(if (brilha) placaAcesa(own, cor!!) else placaPropria(own, aceso))
    bordaPropria(k.fundo, own, if (brilha) cor else null)
    val tinta = own == StripHome.Own.WHITE && (k.icone.drawable as? IconeCruz)?.estilo in TRACO_DE_UMA_COR &&
        !(formatoDesenhado == StripHome.Format.ONLY && !escolhido)
    if (!tinta) { if (k.icone.layerType != View.LAYER_TYPE_NONE) k.icone.setLayerType(View.LAYER_TYPE_NONE, null); return }
    val c = if (aceso) DesignTokens.ORANGE_ON_LIGHT else DesignTokens.NIGHT
    // A tinta vai na camada da view, não no Drawable: o Símbolo desenha por um IconeApp interno, com pincéis
    // próprios, e um colorFilter no Drawable não chegava nele (Sala, 25/11/2026).
    k.icone.setLayerType(View.LAYER_TYPE_HARDWARE, android.graphics.Paint().apply {
        colorFilter = android.graphics.PorterDuffColorFilter(c, android.graphics.PorterDuff.Mode.SRC_IN)
    })
}

/** A cor do item (a do desenho dele na cruz), ou null quando o ícone não é nosso. */
internal fun StripLayer.corDoItem(k: StripLayer.Card): Int? = (k.item.icone as? IconeCruz)?.let { IconeCruz.corLinha(it.tipo) }

/** Placa do card em foco com "Brilho da cor": a do jeito, puxada para a cor do item. */
internal fun StripLayer.placaAcesa(own: StripHome.Own, cor: Int): Int = when (own) {
    StripHome.Own.DARK -> (mistura(DesignTokens.NIGHT, cor, BRILHO_ESCURO) and 0x00FFFFFF) or (200 shl 24)
    StripHome.Own.GLASS -> (cor and 0x00FFFFFF) or (84 shl 24)
    StripHome.Own.WHITE -> mistura(DesignTokens.PAPER, cor, BRILHO_BRANCO)
}

/** Borda fina do vidro; no card aceso com brilho, na cor do item. */
internal fun StripLayer.bordaPropria(f: GradientDrawable, own: StripHome.Own, cor: Int?, fio: Int? = null) {
    val c = when {
        cor != null -> (cor and 0x00FFFFFF) or (150 shl 24)
        fio != null -> fio
        own == StripHome.Own.GLASS -> android.graphics.Color.argb(72, 255, 255, 255)
        own == StripHome.Own.DARK -> android.graphics.Color.argb(26, 255, 255, 255)
        else -> 0
    }
    f.setStroke(if (c == 0) 0 else dpi(1f), c)
}

/**
 * O ícone do card nosso: no Azulejo, a peça das Configurações; o Símbolo (sem animação própria) vira a Linha, que
 * tem o mesmo traço de uma cor e se mexe. Um objeto por card, para cada um ter o seu tempo de animação.
 */
internal fun StripLayer.iconeProprio(d: android.graphics.drawable.Drawable?, mood: StripHome.Mood): android.graphics.drawable.Drawable? {
    val c = d as? IconeCruz ?: return d
    val e = when {
        mood == StripHome.Mood.TILE -> IconeCruz.Estilo.AZULEJO
        c.estilo == IconeCruz.Estilo.SIMBOLO -> IconeCruz.Estilo.LINHA
        else -> c.estilo
    }
    return IconeCruz(c.tipo, e)
}

/**
 * Liga a animação do ícone (a mesma que a cruz tocava): o escolhido, com a linha em foco; no "Brilho da cor" os
 * outros visíveis respiram devagar, um depois do outro. O nível de movimento da HOME manda (PARADO = nenhum).
 */
/** Redução candidata camada_cards (HomeDrawDebug): o card parado numa camada de hardware; o em foco fora. */
internal fun StripLayer.camadaDoCard(k: StripLayer.Card, emFoco: Boolean) {
    val quer = if ("camada_cards" in HomeDrawDebug.reducoes && !emFoco) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE
    if (k.raiz.layerType != quer) k.raiz.setLayerType(quer, null)
}

internal fun StripLayer.moverIconeDoCard(k: StripLayer.Card, escolhido: Boolean, ativa: Boolean, distancia: Int, o: StripHome.Options) {
    val ic = k.icone.drawable as? IconeCruz ?: return
    if ("icones_parados" in HomeDrawDebug.reducoes) { ic.animar(false); return }
    val descEsc = MovimentoAdaptativo.descansoEscolhido(nivel)
    val descCat = MovimentoAdaptativo.descansoCategoria(nivel)
    when {
        !ativa || !isShown -> ic.animar(false)
        escolhido -> ic.animar(descEsc != null, descEsc ?: IconeCruz.DESCANSO_ESCOLHIDO_MS)
        k.own != null && o.mood == StripHome.Mood.GLOW && descCat != null ->
            ic.animar(true, descCat, MovimentoAdaptativo.atrasoCategoria(nivel, distancia))
        else -> ic.animar(false)
    }
}

