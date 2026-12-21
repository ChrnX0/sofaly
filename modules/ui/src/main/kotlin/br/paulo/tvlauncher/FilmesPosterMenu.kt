package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.CatalogActivity.ModoGrade
import br.paulo.tvlauncher.player.Filme
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.Posicao
import br.paulo.tvlauncher.player.Vod
import br.paulo.tvlauncher.resources.R

// Menu do OK segurado no pôster de filme (saiu da FilmesActivity, fase 5 da refatoração G; o das séries mora em SeriesDetail.kt).

/**
 * OK segurado no pôster (14/11/2026): pôr/tirar dos Interesses, marcar como assistido ou não, tirar do Continuar.
 * É como se corrige quando a régua do "concluído" errar.
 */
internal fun FilmesActivity.menuPoster(f: Filme) {
    val pos = posicoes[f.chave]
    val opcoes = ArrayList<Pair<String, () -> Unit>>()
    opcoes += getString(if (f.chave in interesses) R.string.coluna_menu_tirar_interesse else R.string.coluna_menu_por_interesse) to { alternarInteresse(f) }
    if (!Vod.finalizado(pos)) opcoes += getString(R.string.coluna_menu_assistido) to {
        mudarPosicoes(f, { Vod.marcarAssistido(it, f.chave, System.currentTimeMillis()) }, R.string.coluna_marcado_assistido)
    }
    if (Vod.deveRetomar(pos)) opcoes += getString(R.string.coluna_menu_tirar_continuar) to {
        mudarPosicoes(f, { Vod.esquecer(it, f.chave) }, R.string.coluna_tirado_continuar)
        val chaveF = f.chave
        Fundo.rodar { PlayerArmazem.tirarCapaHome(this, serie = false, chave = chaveF) }
    }
    if (Vod.finalizado(pos)) opcoes += getString(R.string.coluna_menu_nao_assistido) to {
        mudarPosicoes(f, { Vod.esquecer(it, f.chave) }, R.string.coluna_marcado_nao_assistido)
    }
    // Destaque da HOME é este filme: dá para tirar (aberto por engano, ou não quer que apareça para as visitas). O
    // destaque mora num arquivo: lido fora da thread da tela, e o menu abre quando ele volta (caça 03/12/2026).
    val app = applicationContext
    Fundo.rodar("filmes-menu") {
        val naHome = runCatching { PlayerArmazem.capaHome(app, serie = false).ficha?.chave == f.chave }.getOrDefault(false)
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (naHome) opcoes += getString(R.string.coluna_menu_tirar_home) to {
                Fundo.rodar { PlayerArmazem.tirarCapaHome(app, serie = false, chave = f.chave) }
                avisoBreve(getString(R.string.coluna_tirado_home, Vod.nomeLimpo(f.nome)))
            }
            Estilo.lista(this, Vod.nomeLimpo(f.nome), opcoes.map { it.first }) { i -> opcoes[i].second() }
        }
    }
}

/** Muda a posição salva (no disco, fora da tela) e refaz Continuar/Assistidos e as etiquetas sem perder o lugar. */
internal fun FilmesActivity.mudarPosicoes(f: Filme, mudar: (Map<String, Posicao>) -> Map<String, Posicao>, aviso: Int) {
    posicoes = mudar(posicoes)
    val chaveF = f.chave; val nova = posicoes[chaveF]
    Fundo.rodar { PlayerArmazem.definirPosicao(this, chaveF, nova) }
    adaptadorGrade.notifyDataSetChanged()
    recalcular(ModoGrade.MANTER_LUGAR)
    avisoBreve(getString(aviso, Vod.nomeLimpo(f.nome)))
}
