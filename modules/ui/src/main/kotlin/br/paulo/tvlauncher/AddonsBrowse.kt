package br.paulo.tvlauncher

import br.paulo.tvlauncher.AddonsActivity.Companion.PAGINA_MINIMA
import br.paulo.tvlauncher.AddonsActivity.EpisodioDe
import br.paulo.tvlauncher.AddonsActivity.FonteDe
import br.paulo.tvlauncher.AddonsActivity.ItemDe
import br.paulo.tvlauncher.AddonsActivity.Linha
import br.paulo.tvlauncher.AddonsActivity.Mais
import br.paulo.tvlauncher.AddonsActivity.Nivel
import br.paulo.tvlauncher.AddonsActivity.Onde
import br.paulo.tvlauncher.AddonsActivity.Secao
import br.paulo.tvlauncher.home.BibliotecaIndice
import br.paulo.tvlauncher.home.BibliotecaUnica
import br.paulo.tvlauncher.home.IconeMidia
import br.paulo.tvlauncher.player.AddonsProtocolo
import br.paulo.tvlauncher.player.AddonsTv
import br.paulo.tvlauncher.player.InfoExterna
import br.paulo.tvlauncher.player.Vod
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.search.BuscaOutrosApps

// Navegação da tela Addons (saiu de AddonsActivity.kt, fase 5 da refatoração G): abrir um catálogo e a página
// seguinte, buscar, abrir um título (episódios por temporada) e listar as fontes de um vídeo. Tudo pela fila `rede`.

/** Roda [trabalho] fora da tela e entrega o resultado em [pronto], se a tela ainda existir. */
internal fun <T> AddonsActivity.emSegundo(trabalho: () -> T, pronto: (T) -> Unit) {
    if (ocupado || rede.isShutdown) return
    ocupado = true
    val meu = ++pedido
    aviso.text = getString(R.string.ad_carregando)
    rede.execute {
        val r = runCatching(trabalho).getOrNull()
        tela.post {
            if (isDestroyed || meu != pedido) return@post
            ocupado = false
            if (r == null) aviso.text = getString(R.string.ad_falhou) else pronto(r)
        }
    }
}

internal fun AddonsActivity.linhaItem(i: AddonsProtocolo.Item, origem: AddonsProtocolo.Instalado?) =
    Linha(if (i.tipo == "series") IconeMidia.Tipo.PASTA else IconeMidia.Tipo.VIDEO, i.nome,
        listOf(i.ano, tipoLegivel(i.tipo)).filter { it.isNotBlank() }.joinToString(" · "), ItemDe(i, origem))

internal fun AddonsActivity.abrirCatalogo(l: AddonsTv.Linha, skip: Int = 0, busca: String? = null) {
    emSegundo({ AddonsTv.catalogo(l, skip, busca = busca) }) { itens ->
        val linhas = itens.map { linhaItem(it, l.addon) }
        anotarNaBiblioteca(itens, l.addon)
        val mais = if (itens.size >= PAGINA_MINIMA) listOf(Linha(IconeMidia.Tipo.MAIS, getString(R.string.ad_mais), null,
            Mais(l, skip + itens.size, busca))) else emptyList()
        val atual = pilha.lastOrNull()
        if (skip > 0 && atual != null && atual.itens.lastOrNull().let { it is Linha && it.alvo is Mais }) {
            // "Mais": troca a linha "Mais" pela página nova, com o foco no 1º título novo.
            val onde = atual.itens.lastIndex
            atual.itens.removeAt(onde); atual.itens.addAll(linhas + mais); atual.foco = onde
            desenhar(contagem(atual))
            return@emSegundo
        }
        val nome = if (busca != null) "${getString(R.string.ad_buscar)}: $busca" else l.cat.nome.ifBlank { l.cat.id }
        entrarNivel(Nivel(nome, (linhas + mais).toMutableList()), if (itens.isEmpty()) getString(R.string.ad_nada) else null)
    }
}

internal fun AddonsActivity.buscar(termo: String) {
    emSegundo({ AddonsTv.buscar(this, termo) }) { achados ->
        val itens = ArrayList<Any>()
        achados.forEach { (l, lista) ->
            itens += Secao("${l.addon.m.nome} · ${tipoLegivel(l.cat.tipo)}")
            lista.forEach { itens += linhaItem(it, l.addon) }
            anotarNaBiblioteca(lista, l.addon)
        }
        entrarNivel(Nivel("${getString(R.string.ad_buscar)}: $termo", itens), if (itens.isEmpty()) getString(R.string.ad_nada) else null)
    }
}

/** Elevação 7.1: filmes e séries vistos nos addons entram no índice da busca única (título, ano, id do IMDb). */
internal fun AddonsActivity.anotarNaBiblioteca(itens: List<AddonsProtocolo.Item>, addon: AddonsProtocolo.Instalado?) {
    val fontes = itens.filter { it.tipo == "movie" || it.tipo == "series" }.map { i ->
        BibliotecaUnica.Fonte(BibliotecaUnica.Origem.ADDON, addon?.m?.nome.orEmpty(), i.nome, i.ano.take(4).toIntOrNull(),
            i.tipo == "series", imdb = i.id.takeIf { InfoExterna.idImdbValido(it) }.orEmpty())
    }
    if (fontes.isEmpty()) return
    val app = applicationContext
    Fundo.rodar("biblioteca") { BibliotecaIndice.anotar(app, fontes) }
}

internal fun AddonsActivity.abrirItem(d: ItemDe) {
    // Filme: direto às fontes. O resto (série, canal) passa pela ficha, que diz se há episódios.
    if (d.item.tipo == "movie") { abrirFontes(d.item.nome, d.item.tipo, d.item.id, null, null, d.item); return }
    emSegundo({ AddonsTv.ficha(this, d.item, d.origem) ?: AddonsProtocolo.Ficha(d.item, emptyList(), "") }) { f ->
        if (f.videos.isEmpty()) { abrirFontes(f.item.nome, d.item.tipo, d.item.id, null, null, f.item); return@emSegundo }
        val itens = ArrayList<Any>()
        var temporada = Int.MIN_VALUE
        f.videos.forEach { v ->
            if (v.temporada != temporada) {
                temporada = v.temporada
                itens += Secao(if (v.temporada == 0) getString(R.string.ad_especiais) else getString(R.string.ad_temporada, v.temporada))
            }
            itens += Linha(IconeMidia.Tipo.VIDEO, getString(R.string.ad_episodio, v.episodio, v.titulo.ifBlank { "" + v.episodio }), null, EpisodioDe(f, v))
        }
        val item = f.item.copy(poster = f.item.poster.ifEmpty { d.item.poster }, sinopse = f.item.sinopse.ifEmpty { d.item.sinopse })
        // Foco no 1º episódio não terminado (onde a pessoa parou).
        val foco = itens.indexOfFirst { val e = (it as? Linha)?.alvo as? EpisodioDe; e != null && !visto(e.v.id) }
        entrarNivel(Nivel(f.item.nome, itens, foco, ficha = f.copy(item = item), item = item), null)
    }
}

/** Busca as fontes de [videoId]. Com [tocarGrupo], toca direto a da mesma "maratona" (próximo episódio). */
internal fun AddonsActivity.abrirFontes(nome: String, tipo: String, videoId: String, serie: AddonsProtocolo.Ficha?, video: AddonsProtocolo.Video?,
                        item: AddonsProtocolo.Item?, tocarGrupo: String? = null) {
    emSegundo({ AddonsTv.fontes(this, tipo, videoId) }) { fontes ->
        if (tocarGrupo != null && visivel) {
            AddonsProtocolo.mesmaMaratona(fontes.map { it.second }, tocarGrupo)?.let { f ->
                val a = fontes.first { it.second == f }.first
                tocar(FonteDe(a, f), serie, video, nome); return@emSegundo
            }
        }
        val itens: MutableList<Any> = fontes.map { (a, f) ->
            Linha(IconeMidia.Tipo.VIDEO, f.nome.ifBlank { a.m.nome }.replace('\n', ' '),
                listOf(a.m.nome, f.descricao.replace('\n', ' ')).filter { it.isNotBlank() }.joinToString(" · "), FonteDe(a, f))
        }.toMutableList()
        // Add-on só de catálogo (TMDB, Mubi, Streaming Catalogs...): sem fonte aqui, mas o Google TV mostra em qual app está.
        val nomeOnde = (serie?.item ?: item)?.nome ?: nome
        val anoOnde = (serie?.item ?: item)?.ano?.take(4)?.toIntOrNull()
        BuscaOutrosApps.ondeAssistir(Vod.nomeLimpo(nomeOnde), anoOnde, BuscaActivity.comGoogleTv(this, emptySet()))?.let {
            itens += Linha(IconeMidia.Tipo.LUPA, getString(R.string.onde_assistir_botao), null, Onde(it))
        }
        val titulo = if (video != null) getString(R.string.ad_episodio, video.episodio, video.titulo.ifBlank { nome }) else nome
        entrarNivel(Nivel(titulo, itens, ficha = serie, video = video, item = item ?: serie?.item),
            if (fontes.isEmpty()) getString(R.string.ad_sem_fontes) else getString(R.string.ad_fontes_resumo))
    }
}
