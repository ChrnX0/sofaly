package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.PlayerActivity
import br.paulo.tvlauncher.resources.R
import android.view.View
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerFiltro
import br.paulo.tvlauncher.player.PlayerLista
import br.paulo.tvlauncher.player.VariantesCanal
import br.paulo.tvlauncher.player.carregar
import br.paulo.tvlauncher.Fundo

/** Lista completa, grade, busca, filtros, favoritos e recentes do player. Saiu do PlayerActivity (G, 03/12/2026). */

internal fun PlayerActivity.abrirLista(focarCategorias: Boolean = false) {
    if (canais.isEmpty()) return
    info.visibility = View.GONE
    lista.abrir(visiveis, guia, favoritos, recentes, categoria, atual, PlayerFiltro.resumo(filtro),
        if (filtro.mostrarOcultas) filtro.ocultas else emptySet(), focarCategorias)
}

internal fun PlayerActivity.abrirGrade(canaisDaGrade: List<Canal>, nome: String) {
    if (canaisDaGrade.isEmpty()) return
    info.visibility = View.GONE
    grade.abrir(canaisDaGrade, guia, nome, atual)
}

/** Recalcula as ocultas e a lista visível (depois de carregar, mudar filtro ou esconder um grupo). */
internal fun PlayerActivity.refiltrar() {
    filtro = filtro.copy(ocultas = PlayerFiltro.ocultasEfetivas(canais, escondidos, liberados), parental = parental)
    familias = VariantesCanal.agrupar(PlayerFiltro.aplicar(canais, filtro))
    visiveis = familias.canais
    // Favoritos e recentes de uma variante que virou "o mesmo canal" passam para ele (senão sumiriam da lista).
    if (familias.apelido.isNotEmpty()) {
        val fav = VariantesCanal.migrarIds(favoritos, familias).toSet()
        if (fav != favoritos) { favoritos = fav; gravar { PlayerArmazem.definirFavoritos(this, fav) } }
        val rec = VariantesCanal.migrarIds(recentes, familias)
        if (rec != recentes) { recentes = rec; gravar { PlayerArmazem.definirRecentes(this, rec) } }
        atual?.let { a -> if (a.id in familias.apelido) atual = visiveis.firstOrNull { it.id == familias.representante(a.id) } ?: a }
    }
}

internal fun PlayerActivity.buscar() {
    janelas.buscar(ultimaBusca) { termo ->
        if (termo.isEmpty()) return@buscar
        ultimaBusca = termo
        // Fora da thread da tela e com UMA consulta para os títulos de agora (antes: uma por canal, na tela; com
        // milhares de canais travava).
        val (g, onde) = guia to visiveis
        Fundo.rodar {
            val titulos = g.titulosAgora(System.currentTimeMillis())
            val achados = PlayerFiltro.buscar(onde, termo, { c -> titulos[c.guiaId] })
            tela.post {
                if (isDestroyed) return@post
                lista.mostrarBusca(termo, achados)
                if (achados.isEmpty()) mostrarAvisoBreve(getString(R.string.player_busca_nada, termo))
            }
        }
    }
}

internal fun PlayerActivity.abrirFiltros() {
    janelas.filtros(if (filtro.mostrarOcultas) canais else visiveisSemFiltroDeNome(), filtro, filtro.ocultas.isNotEmpty() || filtro.parental.ativo,
        aoMudar = { novo -> aplicarFiltro(novo) },
        aoPedirOcultas = { janelas.pedirPin(aoLiberar = { aplicarFiltro(filtro.copy(mostrarOcultas = true)) }, aviso = { mostrarAvisoBreve(it) }) })
}

/** Canais que as opções de filtro consideram: tudo menos as categorias ocultas (sem PIN, elas não contam). */
internal fun PlayerActivity.visiveisSemFiltroDeNome(): List<Canal> = PlayerFiltro.aplicar(canais, PlayerFiltro.Filtro(ocultas = filtro.ocultas, parental = filtro.parental))

internal fun PlayerActivity.aplicarFiltro(novo: PlayerFiltro.Filtro) {
    filtro = novo
    refiltrar()
    abrirLista(focarCategorias = true)   // reabre com o filtro novo, no mesmo lugar
}

/** OK segurado numa categoria: esconde; se ela já estava oculta (aparecendo pelo PIN), volta a mostrar. */
internal fun PlayerActivity.alternarOculto(grupo: String) {
    val oculto = grupo in filtro.ocultas
    if (oculto) {
        escondidos = escondidos - grupo
        if (PlayerFiltro.ehAdulto(grupo)) liberados = liberados + grupo
    } else {
        escondidos = escondidos + grupo
        liberados = liberados - grupo
        if (categoria == PlayerLista.chaveDoGrupo(grupo)) categoria = PlayerLista.TODOS
    }
    val e = escondidos; val l = liberados
    gravar { PlayerArmazem.definirGruposEscondidos(this, e); PlayerArmazem.definirGruposLiberados(this, l) }
    refiltrar()
    abrirLista(focarCategorias = true)
    mostrarAvisoBreve(getString(if (oculto) R.string.player_grupo_mostrado else R.string.player_grupo_oculto,
        grupo.ifEmpty { getString(R.string.player_cat_outros) }))
}

internal fun PlayerActivity.escolherNaLista(c: Canal, chave: String) {
    lista.fechar()
    if (chave != categoria) { categoria = chave; PlayerArmazem.definirCategoria(this, chave) }
    if (c.id != atual?.id) sintonizar(c) else mostrarInfo()
}

internal fun PlayerActivity.alternarFavorito(c: Canal) {
    val antes = favoritos
    favoritos = PlayerLista.alternarFavorito(favoritos, c.id)
    if (favoritos === antes) { mostrarAvisoBreve(getString(R.string.player_favoritos_cheio)); return }
    val virou = c.id in favoritos
    val fav = favoritos
    gravar { PlayerArmazem.definirFavoritos(this, fav) }
    lista.atualizarFavoritos(favoritos)
    mostrarAvisoBreve(getString(if (virou) R.string.player_favorito_pos else R.string.player_favorito_tirou, c.nome))
}

/** Recentes: só grava quando muda o 1º (as novas tentativas do mesmo canal não escrevem no disco). */
internal fun PlayerActivity.lembrarRecente(c: Canal) {
    if (recentes.firstOrNull() == c.id) return
    recentes = PlayerLista.registrarRecente(recentes, c.id)
    val rec = recentes
    gravar { PlayerArmazem.definirRecentes(this, rec) }
}
