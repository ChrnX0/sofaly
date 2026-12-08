package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.atualizarAposMudanca
import br.paulo.tvlauncher.nomeDe
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.MainActivity.Companion.COR_ESCONDIDOS
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.games.JogosTv

/**
 * As prateleiras da tela "Todos os apps": em qual cada app mora, as escolhidas à mão, o nome, a cor do mundo e o
 * "Mover para…". Saiu de HomeAllApps.kt em 08/12/2026 sem mudar nada.
 */

internal fun MainActivity.prateleira(p: String, dados: DadosTodos): AppShelf.Shelf {
    val mundo = CategoriaApps.escolhas(this)[p]?.let { id -> CategoriaApps.DESTINOS.firstOrNull { it.id == id } }
    return AppShelf.decide(p, prateleirasManuais()[p], JogosTv.ehJogo(this, p), catsFicha?.get(p), categoria(p), p in dados.sistema, mundo)
}

internal fun MainActivity.prateleirasManuais(): Map<String, String> = AppShelf.fromJson(prefsApps().getString("shelves", null))

internal fun MainActivity.nomePrateleira(s: AppShelf.Shelf): String = getString(when (s) {
    AppShelf.Shelf.ENTERTAINMENT -> R.string.aa_shelf_entertainment
    AppShelf.Shelf.VIDEO -> R.string.aa_shelf_video
    AppShelf.Shelf.SPORTS -> R.string.aa_shelf_sports
    AppShelf.Shelf.KIDS -> R.string.aa_shelf_kids
    AppShelf.Shelf.MUSIC_AUDIO -> R.string.aa_shelf_music_audio
    AppShelf.Shelf.NEWS -> R.string.aa_shelf_news
    AppShelf.Shelf.GAMES -> R.string.aa_shelf_games
    AppShelf.Shelf.EDUCATION -> R.string.aa_shelf_education
    AppShelf.Shelf.HEALTH_FITNESS -> R.string.aa_shelf_health_fitness
    AppShelf.Shelf.LIFESTYLE -> R.string.aa_shelf_lifestyle
    AppShelf.Shelf.TOOLS -> R.string.aa_shelf_tools
    AppShelf.Shelf.SYSTEM -> R.string.aa_shelf_system
    AppShelf.Shelf.OTHER -> R.string.aa_shelf_other
})

/** A cor do mundo da cruz em que a prateleira mora (decisão 3 da crítica de 19/11: cor fixa por mundo). */
internal fun MainActivity.corPrateleira(s: AppShelf.Shelf): Int = if (s == AppShelf.Shelf.SYSTEM) COR_ESCONDIDOS else when (s.world) {
    CruzLogica.Categoria.ASSISTIR -> DesignTokens.WORLD_WATCH
    CruzLogica.Categoria.OUVIR -> DesignTokens.WORLD_LISTEN
    CruzLogica.Categoria.JOGAR -> DesignTokens.WORLD_PLAY
    else -> DesignTokens.WORLD_APPS
}

/** "Mover para…" nas prateleiras: grava a prateleira e leva o mundo da cruz junto (um lugar só decide). */
internal fun MainActivity.moverPrateleira(p: String) {
    val dados = todosEstado.dadosTodos ?: DadosTodos(emptySet(), emptyList())
    val atual = prateleira(p, dados)
    val manual = prateleirasManuais()[p]
    val destinos = AppShelf.Shelf.entries.filter { it != AppShelf.Shelf.GAMES || JogosTv.cardLigado(this) || JogosTv.ehJogo(this, p) }
    val nomes = listOf<CharSequence>(getString(R.string.aa_move_auto) + if (manual == null) getString(R.string.pp_ativo) else "") +
        destinos.map { s -> nomePrateleira(s) + if (manual != null && s == atual) getString(R.string.pp_ativo) else "" }
    menuAberto = Estilo.lista(this, getString(R.string.cruz_mover_titulo, nomeDe(p)), nomes) { i ->
        val m = prateleirasManuais().toMutableMap()
        val eraJogo = JogosTv.ehJogo(this, p)
        if (i == 0) {
            m.remove(p)
            // Automático também apaga o mundo escolhido à mão na cruz (volta tudo a seguir a ficha).
            if (!eraJogo) CategoriaApps.escolher(this, p, CategoriaApps.automatica(p, categoria(p), catsFicha?.get(p)), categoria(p), false, catsFicha?.get(p))
        } else {
            val s = destinos[i - 1]
            m[p] = s.id
            CategoriaApps.escolher(this, p, s.world, categoria(p), eraJogo, catsFicha?.get(p))
        }
        prefsApps().edit().putString("shelves", AppShelf.toJson(m)).apply()
        atualizarAposMudanca(null)
        montarTodos(p)
    }
}
