package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.HomeConstants
import br.paulo.tvlauncher.resources.R
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.home.CustomIcons
import br.paulo.tvlauncher.home.HomeCruz
import br.paulo.tvlauncher.home.HomeAppArt
import br.paulo.tvlauncher.home.HomeAppLoader.Item
import br.paulo.tvlauncher.home.IconeCruz
import br.paulo.tvlauncher.home.LayoutHome
import br.paulo.tvlauncher.home.PacoteIcones
import br.paulo.tvlauncher.home.StripHome
import br.paulo.tvlauncher.home.bannerTodos
import br.paulo.tvlauncher.home.pacoteDoItem
import br.paulo.tvlauncher.settings.Planos
import br.paulo.tvlauncher.home.recriar

/*
 * Os ícones e banners da cruz da HOME (refatoração G, frente A passo 5, 03/12/2026: saiu da MainActivity só mudando de
 * arquivo): o ícone de cada lugar, a troca do desenho do Sofaly, o ícone de cada app (preparado fora da tela) e o
 * banner de cada item da faixa. Extensões da MainActivity no mesmo pacote.
 */

internal fun MainActivity.icCruz(lugar: String, tipo: IconeCruz.Tipo) = iconesDaCruz.porLugar.getOrPut(lugar) { IconeCruz(tipo, iconesDaCruz.trocados[tipo] ?: iconesDaCruz.estilo) }

/**
 * "Trocar ícone" de um item do Sofaly (21/11/2026): o desenho, com a prévia de cada conjunto na própria linha. "Seguir o
 * conjunto" apaga a troca. A HOME se refaz para todos os lugares com esse tipo mudarem juntos. A escolha "a categoria
 * dele" saiu em 03/12/2026: a barra única não desenha o ícone do mundo a partir dela (WorldMotion/WorldGlyph). [opcoes] =
 * as da barra no mundo do item: onde o Símbolo sai igual à Linha ele não aparece repetido (StripHome.iconChoices).
 */
internal fun MainActivity.trocarIconeSofaly(tipo: IconeCruz.Tipo, nome: String, opcoes: StripHome.Options) {
    fun escolherDesenho(t: IconeCruz.Tipo, rotulo: String) {
        val lado = (40 * resources.displayMetrics.density).toInt()
        fun comDesenho(e: IconeCruz.Estilo, texto: String): CharSequence {
            val d = IconeCruz(t, e).apply { setBounds(0, 0, lado * 6 / 5, lado) }
            return android.text.SpannableString("\u00A0  $texto").apply {
                setSpan(android.text.style.ImageSpan(d, android.text.style.DynamicDrawableSpan.ALIGN_BOTTOM), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        val atual = LayoutHome.iconeTrocado(this, t)
        val estilos = StripHome.iconChoices(opcoes, atual)
        val conjunto = LayoutHome.iconesCruz(this)
        val nomes = listOf(comDesenho(conjunto, getString(R.string.cruz_icone_seguir, getString(LayoutHome.nomeIcones(conjunto))))) +
            estilos.map { comDesenho(it, getString(LayoutHome.nomeIcones(it))) }
        menuAberto = Estilo.lista(this, getString(R.string.cruz_icone_de, rotulo), nomes,
            marcadas = listOf(if (atual == null) 0 else estilos.indexOf(atual) + 1)) { i ->
            val novo = if (i == 0) null else estilos[i - 1]
            if (novo == atual) return@lista
            LayoutHome.trocarIcone(this, t, novo)
            recriar("icone")
        }
    }
    escolherDesenho(tipo, nome)
}

internal fun MainActivity.icApp(item: Item) = iconesDaCruz.porApp.getOrPut(item) {
    iconesDaCruz.bitmapApp[item.pacote]?.takeIf { it.first == iconesDaCruz.estiloApp }?.second?.let { android.graphics.drawable.BitmapDrawable(resources, it) }
        ?: item.icone.constantState?.newDrawable(resources) ?: item.icone
}

/** O ícone da cruz de [item] ainda falta no estilo escolhido (e há cruz). */
internal fun MainActivity.precisaIconeCruz(item: Item) = cruz != null && iconesDaCruz.bitmapApp[item.pacote]?.first != iconesDaCruz.estiloApp

/**
 * Faz o ícone de [item] no estilo escolhido (roda na fila dos apps). Banner: a arte de TV em 16:9 com cantos
 * arredondados, ou o ícone sobre a cor dele quando o app não tem banner. Redondo: o ícone num círculo. Solto: o
 * traço do ícone sem fundo (sem traço legível, o redondo). Tamanho: o do ícone grande da cruz, em pixels da TV.
 */
internal fun MainActivity.prepararIconeCruz(item: Item) {
    if (!precisaIconeCruz(item)) return
    // Ícone de pacote (ou trocado à mão): só o banner usa (vence a arte do app); HomeAppArt desenha (HOME passo 2).
    val doPacote = if (iconesDaCruz.estiloApp == LayoutHome.IconeAppCruz.BANNER && item.pacote in HomeConstants.iconeDePacote)
        CustomIcons.icone(this, item.pacote, null) else null
    val bmp = HomeAppArt.crossIcon(this, item, iconesDaCruz.estiloApp, capasDaHome.porPacote[item.pacote], doPacote)
    if (bmp != null) iconesDaCruz.bitmapApp[item.pacote] = iconesDaCruz.estiloApp to bmp
}

/** Banner de TV de um item da barra única (mesmo cache de "Todos os apps"); null para os atalhos nossos. */
internal fun MainActivity.bannerDaFaixa(item: br.paulo.tvlauncher.home.HomeCruz.Item, pronto: (Drawable?) -> Unit) {
    if (iconesDaCruz.estiloApp != LayoutHome.IconeAppCruz.BANNER) return pronto(null)   // Redondo/Só o símbolo: o card fica com o ícone do item (prepararIconeCruz), não com o banner de TV (varredura de 03/12/2026)
    val p = pacoteDoItem(item.id) ?: return pronto(null)
    // 24/11/2026 (extensões, proposta B): ícone trocado à mão ou de um pacote de ícones vence o banner do app, como
    // no resto da HOME. Ícone largo (pacotes feitos para TV, 16:9) vira o banner do card; quadrado fica no card com
    // a placa de cor (null = o card mostra o ícone do item, que já vem do pacote).
    val trocado = CustomIcons.escolha(this, p) != null ||
        (PacoteIcones.escolhido(this).let { it.isNotEmpty() && !it.startsWith(PacoteIcones.EMBUTIDO) } && Planos.permite(this, Planos.Recurso.PLUGINS))
    if (trocado) {
        Fundo.rodar("FaixaBannerPacote") {
            val d = runCatching { CustomIcons.icone(this, p, null) ?: PacoteIcones.icone(this, p, null) }.getOrNull()
            val largo = d != null && d.intrinsicHeight > 0 && d.intrinsicWidth >= d.intrinsicHeight * 3 / 2
            if (d != null) { ui.post { if (!isDestroyed) pronto(if (largo) d else null) }; return@rodar }
            val b = runCatching { bannerTodos(p) }.getOrNull()
            ui.post { if (!isDestroyed) pronto(b) }
        }
        return
    }
    bannersTodos[p]?.let { pronto(it); return }
    Fundo.rodar("FaixaBanner") {
        val d = runCatching { bannerTodos(p) }.getOrNull()
        if (d != null) bannersTodos[p] = d
        ui.post { if (!isDestroyed) pronto(d) }
    }
}
