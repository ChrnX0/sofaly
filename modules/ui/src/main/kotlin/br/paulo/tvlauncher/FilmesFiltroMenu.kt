package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.player.CatalogActivity.ModoGrade
import br.paulo.tvlauncher.player.FilmesFiltro

// O filtro combinado e o sorteio dos Filmes (ideia 23), fora de FilmesActivity.kt (fase 5 da Refatoração G).
// O menu "Filtro" (menuFiltroUnico) continua na tela e chama estas funções.

internal fun FilmesActivity.nomeGenero(g: FilmesFiltro.Genero) = getString(when (g) {
    FilmesFiltro.Genero.ACAO -> R.string.genero_acao
    FilmesFiltro.Genero.AVENTURA -> R.string.genero_aventura
    FilmesFiltro.Genero.COMEDIA -> R.string.genero_comedia
    FilmesFiltro.Genero.DRAMA -> R.string.genero_drama
    FilmesFiltro.Genero.TERROR -> R.string.genero_terror
    FilmesFiltro.Genero.SUSPENSE -> R.string.genero_suspense
    FilmesFiltro.Genero.ROMANCE -> R.string.genero_romance
    FilmesFiltro.Genero.FICCAO -> R.string.genero_ficcao
    FilmesFiltro.Genero.FANTASIA -> R.string.genero_fantasia
    FilmesFiltro.Genero.ANIMACAO -> R.string.genero_animacao
    FilmesFiltro.Genero.INFANTIL -> R.string.genero_infantil
    FilmesFiltro.Genero.DOCUMENTARIO -> R.string.genero_documentario
    FilmesFiltro.Genero.CRIME -> R.string.genero_crime
    FilmesFiltro.Genero.GUERRA -> R.string.genero_guerra
    FilmesFiltro.Genero.FAROESTE -> R.string.genero_faroeste
    FilmesFiltro.Genero.MUSICAL -> R.string.genero_musical
})

internal fun FilmesActivity.nomeEpoca(c: FilmesFiltro.Criterios): String? =
    c.ano?.toString() ?: c.decada?.let { getString(R.string.filmes_filtro_decada, it) }

internal fun FilmesActivity.nomeNota(n: Int) = "★ " + getString(R.string.filmes_filtro_nota_min, n)

/** "Ação · Anos 1990 · ★ 7+ · não vistos": o que está filtrando, para o título da coluna. */
internal fun FilmesActivity.resumoFiltro(): String = listOfNotNull(
    nomeListaFiltro(), filtro.genero?.let { nomeGenero(it) }, nomeEpoca(filtro), filtro.notaMin?.let { nomeNota(it) },
    if (filtro.naoVistos) getString(R.string.filmes_filtro_nao_vistos_curto) else null,
).joinToString(" · ")

/**
 * As listas de fora como opção do Filtro: chave da linha da coluna ("x:…") e nome. Só as que têm filme no catálogo
 * (as mesmas linhas da coluna, já em ordem alfabética): listas de séries escolhidas no MDBList apareciam aqui com 0
 * filmes (visto na Sala, 19/11/2026).
 */
internal fun FilmesActivity.listasDoFiltro(): List<Pair<String, String>> = itens.filter { it.chave.startsWith("x:") }.map { it.chave to it.nome }

internal fun FilmesActivity.nomeListaFiltro(): String? = filtro.lista?.let { k -> listasDoFiltro().firstOrNull { it.first == k }?.second ?: getString(R.string.pp_carregando) }

internal fun FilmesActivity.escolherLista() {
    val opcoes = listOf<Pair<String, String>?>(null) + listasDoFiltro()
    val marcada = opcoes.indexOfFirst { it?.first == filtro.lista }.coerceAtLeast(0)
    Estilo.lista(this, getString(R.string.filmes_filtro_titulo),
        opcoes.map { it?.second ?: getString(R.string.filmes_filtro_qualquer) }, listOf(marcada)) { i ->
        aplicarFiltro(filtro.copy(lista = opcoes[i]?.first)); menuFiltro()
    }
}

internal fun FilmesActivity.aplicarFiltro(novo: FilmesFiltro.Criterios) {
    filtro = novo
    recalcular(ModoGrade.NOVA)   // a cor do "Filtro" na coluna muda junto
}



/** O menu do filtro (Estilo.lista, como o da Ordem). Cada escolha aplica na hora e volta a este menu. */
internal fun FilmesActivity.menuFiltro() {
    val vis = filmes
    val pronto = opcoesFiltro?.takeIf { it.first === vis }
    if (pronto == null) {
        val ano = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        Fundo.rodar {
            val o = Triple(vis, FilmesFiltro.generosPresentes(vis), FilmesFiltro.epocasPresentes(vis, ano))
            tela.post { if (!isDestroyed) { opcoesFiltro = o; menuFiltro() } }
        }
        return
    }
    val qualquer = getString(R.string.filmes_filtro_qualquer)
    val linhas = arrayListOf<CharSequence>(
        getString(R.string.filmes_filtro_genero, filtro.genero?.let { nomeGenero(it) } ?: qualquer),
        getString(R.string.filmes_filtro_epoca, nomeEpoca(filtro) ?: qualquer),
        getString(R.string.filmes_filtro_nota, filtro.notaMin?.let { nomeNota(it) } ?: qualquer),
        getString(R.string.filmes_filtro_nao_vistos, getString(if (filtro.naoVistos) R.string.filmes_filtro_sim else R.string.filmes_filtro_nao)),
    )
    // "Lista" (19/11/2026, pedido do Paulo) só aparece com alguma lista de fora escolhida; vai por último antes de Limpar.
    val temListas = listasDoFiltro().isNotEmpty() || filtro.lista != null
    if (temListas) linhas += getString(R.string.filmes_filtro_lista, nomeListaFiltro() ?: qualquer)
    if (filtro.ativo) linhas += getString(R.string.filmes_filtro_limpar)
    Estilo.lista(this, getString(R.string.filmes_filtro_titulo), linhas) { i ->
        when {
            i == 0 -> escolherGenero(pronto.second)
            i == 1 -> escolherEpoca(pronto.third)
            i == 2 -> escolherNota()
            i == 3 -> { aplicarFiltro(filtro.copy(naoVistos = !filtro.naoVistos)); menuFiltro() }
            i == 4 && temListas -> escolherLista()
            else -> aplicarFiltro(FilmesFiltro.Criterios())
        }
    }
}

internal fun FilmesActivity.escolherGenero(generos: List<FilmesFiltro.Genero>) {
    if (generos.isEmpty()) { avisoBreve(getString(R.string.filmes_filtro_sem_genero)); return }
    val opcoes = listOf<FilmesFiltro.Genero?>(null) + generos
    val marcada = opcoes.indexOf(filtro.genero).coerceAtLeast(0)
    Estilo.lista(this, getString(R.string.filmes_filtro_titulo),
        opcoes.map { it?.let { g -> nomeGenero(g) } ?: getString(R.string.filmes_filtro_qualquer) }, listOf(marcada)) { i ->
        aplicarFiltro(filtro.copy(genero = opcoes[i])); menuFiltro()
    }
}

internal fun FilmesActivity.escolherEpoca(epocas: Pair<List<Int>, List<Int>>) {
    // null = qualquer; ano positivo (2026); década negativa (-1990), para não confundir com um ano.
    val opcoes = listOf<Int?>(null) + epocas.first + epocas.second.map { -it }
    val atual = filtro.ano ?: filtro.decada?.let { -it }
    val marcada = opcoes.indexOf(atual).coerceAtLeast(0)
    Estilo.lista(this, getString(R.string.filmes_filtro_titulo), opcoes.map { o ->
        when { o == null -> getString(R.string.filmes_filtro_qualquer); o > 0 -> o.toString(); else -> getString(R.string.filmes_filtro_decada, -o) }
    }, listOf(marcada)) { i ->
        val o = opcoes[i]
        aplicarFiltro(filtro.copy(ano = o?.takeIf { it > 0 }, decada = o?.takeIf { it < 0 }?.let { -it })); menuFiltro()
    }
}

internal fun FilmesActivity.escolherNota() {
    val opcoes = listOf<Int?>(null) + FilmesFiltro.NOTAS
    val marcada = opcoes.indexOf(filtro.notaMin).coerceAtLeast(0)
    Estilo.lista(this, getString(R.string.filmes_filtro_titulo), opcoes.map { n ->
        n?.let { nomeNota(it) } ?: getString(R.string.filmes_filtro_qualquer)
    }, listOf(marcada)) { i -> aplicarFiltro(filtro.copy(notaMin = opcoes[i])); menuFiltro() }
}

/** Sorteio: um filme da grade como está (categoria + filtro), preferindo os Interesses; abre a ficha dele. */
internal fun FilmesActivity.sortear() {
    val g = naGrade; val ints = interesses; val pos = posicoes
    Fundo.rodar {
        val f = FilmesFiltro.sortear(g, ints, pos)
        tela.post {
            if (isDestroyed) return@post
            if (f == null) avisoBreve(getString(R.string.filmes_sorteio_vazio)) else abrirFicha(f, trocar = true)
        }
    }
}
