package br.paulo.tvlauncher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.FrameLayout.LayoutParams
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.home.StripLayer.Companion.ICONE_LADO
import br.paulo.tvlauncher.home.StripLayer.Companion.ICONE_SO
import br.paulo.tvlauncher.home.StripLayer.Companion.LADO_VAO
import br.paulo.tvlauncher.home.StripLayer.Companion.NOME_FORA_SOBRA
import br.paulo.tvlauncher.home.StripLayer.Companion.ROTULO_SP
import br.paulo.tvlauncher.image.Images

// Os cards de um mundo da barra única ([StripLayer]): criar, guardar para a volta, pedir o banner e a cor da placa de um app.
// Saiu de StripLayer.kt (fase 5 da refatoração G) sem mudar comportamento.

internal fun StripLayer.refazerCards(c: HomeCruz.Categoria, o: StripHome.Options, look: br.paulo.tvlauncher.settings.SystemLook?) {
    for (k in cards) { (k.icone.drawable as? IconeCruz)?.animar(false); k.raiz.animate().cancel(); removeView(k.raiz); k.fora?.let { it.animate().cancel(); removeView(it) } }
    val guardar = "guardar_cards" !in HomeDrawDebug.desligadas
    // O que sai fica guardado com os itens com que foi feito (o card guarda o item dele; o mesmo mundo com outra lista não volta).
    val saiu = catDosCards
    if (guardar && saiu != null && cards.isNotEmpty() && opcoesDesenhadas != null)
        guardados[saiu] = StripLayer.Conjunto(cards.map { it.item }, opcoesDesenhadas!!, lookDesenhado, ArrayList(cards), barras)
    if (!guardar) guardados.clear()
    cards.clear()
    barras = HashMap()
    catDosCards = c.cat
    val volta = guardados.remove(c.cat)
    if (volta != null && volta.o == o && volta.look == look && volta.itens.size == c.itens.size &&
        volta.itens.indices.all { mesmoCard(volta.itens[it], c.itens[it]) }) {
        for (k in volta.cards) {
            addView(k.raiz, indexOfChild(anel), k.raiz.layoutParams)
            k.fora?.let { addView(it, indexOfChild(anel), it.layoutParams) }
            cards += k
        }
        barras = volta.barras
        return
    }
    val fmt = o.format
    for (item in c.itens) {
        val raiz = FrameLayout(context)
        val app = ehApp(item.id)
        val conteudo = item.id.startsWith("card:")
        // Card nosso (TV, Séries, Filmes, Rede...): placa clara como a dos apps, com o ícone na linha do nome
        // (Paulo, 25/11/2026: o marrom "tinha um destaque feio"; ícone alinhado à descrição, igual ao card do YouTube).
        val own = if (!app && !conteudo && fmt != StripHome.Format.LOGO) o.own else null
        val claro = own == StripHome.Own.WHITE
        // Vidro escuro (o padrão) segue o tema do sistema, como os itens nossos das Fileiras (RowsHome.ownLook): no
        // Vidro colorido, vidro grafite com fio claro e o desenho do ícone na cor exclusiva dele.
        val tema = (item.icone as? IconeCruz)?.takeIf { own == StripHome.Own.DARK && o.mood != StripHome.Mood.TILE }
            ?.let { CardSkin.ownLook(br.paulo.tvlauncher.settings.SystemLook.atual, it.tipo.name) }
        val fundo = GradientDrawable().apply {
            cornerRadius = dp(o.raio)
            setColor(when {
                conteudo -> DesignTokens.NIGHT
                fmt == StripHome.Format.LOGO -> 0   // logo solto: sem placa
                app -> fundoDoIcone(item.icone)
                else -> tema?.placa ?: placaPropria(own, false)
            })
        }
        if (own == StripHome.Own.GLASS) fundo.setStroke(dpi(1f), android.graphics.Color.argb(72, 255, 255, 255))
        if (own == StripHome.Own.DARK) fundo.setStroke(dpi(1f), android.graphics.Color.argb(26, 255, 255, 255))
        raiz.background = fundo
        raiz.clipToOutline = true
        fadeLeve(raiz)
        val banner = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE }
        raiz.addView(banner, LayoutParams(dpi(o.cardW), LayoutParams.MATCH_PARENT))
        // Com a pele do tema, o card nosso é o das Fileiras: só o ícone, maior e no meio, sem o nome (o nome do app em foco
        // já está na linha do mundo). Paulo, 28/11/2026: "os cards eu pedi no mesmo visual da foto".
        val soIcone = tema != null
        val lado = own != null && fmt.rotuloDentro && !soIcone   // ícone ao lado do nome
        val proprio = LinearLayout(context).apply {
            orientation = if (lado) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; gravity = Gravity.CENTER
        }
        val rotulo = if (!fmt.rotuloDentro || soIcone || o.hideLabels) null else texto(ROTULO_SP, forte, if (claro) DesignTokens.NIGHT else DesignTokens.CREAM).apply {
            setShadowLayer(0f, 0f, 0f, 0)   // dentro do card não leva a sombra da linha do mundo
            includeFontPadding = false; gravity = Gravity.CENTER; text = item.nome
            breakStrategy = android.text.Layout.BREAK_STRATEGY_BALANCED
        }
        // Nome que não cabe numa linha ("Dormir em 30 min") vai inteiro em duas, com o ícone menor: nunca "Dormir em 30 m…".
        // Uma palavra só que não cabe ("Configurações" na grade) não se parte ao meio: a letra diminui até caber.
        val cabe = dp(o.cardW - 12f - (if (lado) o.cardH * ICONE_LADO + LADO_VAO else 0f))
        val largo = rotulo != null && rotulo.paint.measureText(item.nome) > cabe
        val umaPalavra = !item.nome.trim().contains(' ')
        if (largo && umaPalavra) rotulo?.let { it.textSize = ROTULO_SP * maxOf(0.75f, cabe / it.paint.measureText(item.nome)) }   // em sp
        val duasLinhas = largo && !umaPalavra
        rotulo?.apply { maxLines = if (duasLinhas) 2 else 1; ellipsize = TextUtils.TruncateAt.END }
        val tamIcone = o.cardH * when {
            fmt == StripHome.Format.LOGO -> 0.8f
            fmt == StripHome.Format.ROUND -> 0.6f
            soIcone -> ICONE_SO
            lado -> ICONE_LADO
            rotulo == null -> 0.56f
            duasLinhas -> 0.36f
            else -> 0.48f
        }
        // A capa de um card de conteúdo é UM Drawable: em duas ImageViews, os limites da menor ganhavam e a capa saía
        // num cantinho (Sala, 24/11/2026). Ela fica só no banner.
        val desenho = when {
            conteudo -> null
            // Tema sem cor própria no ícone (Vidro): traço creme, como as Configurações e as Fileiras (Sala, 29/11/2026: o
            // Vidro mudava as Configurações e a barra seguia colorida).
            tema != null -> (item.icone as IconeCruz).let { c -> IconeCruz(c.tipo, IconeCruz.Estilo.LINHA).apply { corFixa = tema.tinta ?: DesignTokens.CREAM } }
            own != null -> iconeProprio(item.icone, o.mood)
            else -> item.icone
        }
        val ic = ImageView(context).apply { setImageDrawable(desenho); scaleType = ImageView.ScaleType.FIT_CENTER }
        proprio.addView(ic, LinearLayout.LayoutParams(dpi(tamIcone), dpi(tamIcone)))
        if (rotulo != null && lado) {
            rotulo.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            rotulo.maxWidth = cabe.toInt()
            proprio.addView(rotulo, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dpi(LADO_VAO) })
        } else if (rotulo != null) proprio.addView(rotulo, LinearLayout.LayoutParams(dpi(o.cardW - 12f), -2).apply { topMargin = dpi(3f) })
        raiz.addView(proprio, LayoutParams(dpi(o.cardW), LayoutParams.MATCH_PARENT))
        // Card de conteúdo (capa de filme/episódio de dentro do app, AppChannels): a capa ocupa o card inteiro.
        if (conteudo) {
            banner.scaleType = if (fmt == StripHome.Format.ROUND || o.cardW < o.cardH * 1.5f) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_XY
            banner.setImageDrawable(item.icone); banner.visibility = View.VISIBLE
            proprio.visibility = View.INVISIBLE
        }
        val nomeFoco = texto(15f, forte, if (claro) DesignTokens.NIGHT else DesignTokens.CREAM).apply {
            setShadowLayer(0f, 0f, 0f, 0)
            maxLines = 1; includeFontPadding = false; gravity = Gravity.CENTER_VERTICAL; text = item.nome
            visibility = View.GONE
        }
        raiz.addView(nomeFoco, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply { marginStart = dpi(o.cardW) })
        // Progresso (filme pela metade, programa no ar) DENTRO do pé do card, só a parte vista e na cor da marca
        // (Paulo, 28/11/2026: "a barra vai para de baixo do card, fica menos poluído"; a porcentagem fica no texto).
        // 30/11/2026 (Paulo: "pode por, mas a barra tem que ser real"): trilho claro com o total embaixo da parte vista,
        // para 8% ler como 8% a 3 m (só o fio laranja curto sumia). Todo card com progresso de verdade tem a mesma barra.
        // Sala v480801: colada no pé, no card em foco ela se fundia com a borda creme e o trilho sumia. Agora é uma pílula
        // recuada dentro do card (como a do Google TV e da Netflix), igual com e sem foco.
        if (item.progresso != null) porBarra(raiz, item, o)
        addView(raiz, indexOfChild(anel), LayoutParams(dpi(o.cardW), dpi(o.cardH)))
        // Redondo: o nome fica embaixo do círculo, sempre à vista (como os apps de um celular).
        val fora = if (!fmt.nomeEmbaixo || o.hideLabels) null else texto(12f, media, desc2).apply {
            gravity = Gravity.CENTER_HORIZONTAL; text = item.nome; ellipsize = TextUtils.TruncateAt.END
            alpha = 0f
        }
        fora?.let { fadeLeve(it); addView(it, indexOfChild(anel), LayoutParams(dpi(o.cardW + NOME_FORA_SOBRA), LayoutParams.WRAP_CONTENT)) }
        cards += StripLayer.Card(item, raiz, banner, proprio, ic, nomeFoco, rotulo, fora, fundo, conteudo, own, tema).also { porSelo(it, item) }
        tingir(cards.last(), escolhido = false, focada = false)
    }
}

/**
 * Novidade agora em [item]: etiqueta de vidro no canto com a palavra (AO VIVO, GRAVANDO, TOCANDO...), ponto da marca antes
 * (Paulo, 28/11/2026: "pontinho não é intuitivo", escolheu a etiqueta; refs. Tubi "New Episode", Insight Timer "LIVE").
 * Tira a que estava.
 */
private fun StripLayer.porSelo(k: StripLayer.Card, item: HomeCruz.Item) {
    k.selo?.let { k.raiz.removeView(it) }
    k.selo = seloDe(item.situacao)?.let { palavra -> etiqueta(palavra).also {
        k.raiz.addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { topMargin = dpi(5f); marginEnd = dpi(5f) })
    } }
}

/**
 * Os itens do mundo na tela chegaram de novo com os mesmos ids (HomeCruz.definir): os cards acompanham o que eles mostram.
 * Sem isto a etiqueta (AO VIVO, TOCANDO, CONECTADO) e o nome só mudavam depois de sair do mundo e voltar (24/12/2026).
 * A etiqueta troca no lugar; nome ou ícone novos refazem os cards. Devolve true quando refez (quem chama posiciona).
 */
internal fun StripLayer.acompanhar(c: HomeCruz.Categoria, o: StripHome.Options): Boolean {
    if (cards.size != c.itens.size || cards.indices.any { cards[it].item.id != c.itens[it].id }) return false   // outra lista: mostrar refaz
    if (cards.indices.any { val a = cards[it].item; val b = c.itens[it]; a.nome != b.nome || a.icone !== b.icone }) {
        refazerCards(c, o, lookDesenhado)
        return true
    }
    for ((i, k) in cards.withIndex()) {
        val novo = c.itens[i]
        if (seloDe(k.item.situacao) != seloDe(novo.situacao)) porSelo(k, novo)
        // A barra anda no lugar, sem refazer o card (a TV ao vivo vai enchendo a cada minuto; Paulo, 30/11/2026). Progresso
        // que chegou depois do card (guia carregou, internet voltou, app passou a dizer a posição): a barra nasce aqui.
        val p = fracaoDaBarra(novo.progresso)
        if (novo.id !in barras && p != null) porBarra(k.raiz, novo, o)
        barras[novo.id]?.let { b ->
            (b.parent as? View)?.visibility = if (p == null) View.GONE else View.VISIBLE
            if (p != null && b.scaleX != p) b.scaleX = p
        }
        k.item = novo
    }
    return false
}

/**
 * O card feito para [a] serve para [b]: o que o card mostra é igual (o mesmo ícone, o mesmo objeto). A HOME troca os
 * itens por objetos novos a cada atualização (HomeCruz.definir); com o mesmo conteúdo, o card guardado vale.
 */
internal fun StripLayer.mesmoCard(a: HomeCruz.Item, b: HomeCruz.Item) = a === b ||
    (a.id == b.id && a.nome == b.nome && a.icone === b.icone && a.progresso == b.progresso && a.situacao == b.situacao)

internal fun StripLayer.pedirBanner(k: StripLayer.Card, o: StripHome.Options) {
    if (k.pediu || !o.format.banner || !ehApp(k.item.id)) return
    k.pediu = true
    val f = bannerDe ?: return
    f(k.item) { d ->
        if (d == null) return@f
        // O card saiu da tela (está guardado com o mundo dele): pede de novo quando ele voltar.
        if (!cards.contains(k)) { k.pediu = false; return@f }
        k.banner.setImageDrawable(d)
        k.temBanner = true
        // "Só o escolhido": o banner só aparece no card em foco (o próximo passo arruma; aqui não mexe nos outros)
        if (formatoDesenhado == StripHome.Format.ONLY && k.fundo.alpha == 0) return@f
        // Logo solto: o banner é o logo, inteiro e sem corte, sem placa atrás
        if (formatoDesenhado == StripHome.Format.LOGO) k.banner.scaleType = ImageView.ScaleType.FIT_CENTER
        k.banner.visibility = View.VISIBLE
        k.proprio.visibility = View.INVISIBLE
    }
}

internal fun StripLayer.ehApp(id0: String) = id0.removePrefix(PREFIXO_CONTINUAR).let { id ->
    id.startsWith("app:") || id.startsWith("c:jogo:") || id.startsWith("c:midia:") }

/** O fundo do card de um app sem banner: a cor média do ícone, escurecida (o logo aparece como numa placa da marca). */
internal fun StripLayer.fundoDoIcone(d: Drawable): Int = try {
    val b = Images.create("home/StripCards", 8, 8, Bitmap.Config.ARGB_8888)
    val cv = Canvas(b)
    val antes = d.bounds
    d.setBounds(0, 0, 8, 8); d.draw(cv); d.bounds = antes
    var r = 0L; var g = 0L; var bl = 0L; var n = 0L
    for (y in 0 until 8) for (x in 0 until 8) {
        val p = b.getPixel(x, y)
        val a = p ushr 24
        if (a < 128) continue
        r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; bl += p and 0xFF; n++
    }
    b.recycle()
    if (n == 0L) mistura(DesignTokens.CREAM, DesignTokens.NIGHT, 0.85f)
    else mistura((0xFF shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (bl / n).toInt(), DesignTokens.NIGHT, 0.55f)
} catch (e: Exception) { mistura(DesignTokens.CREAM, DesignTokens.NIGHT, 0.85f) }
