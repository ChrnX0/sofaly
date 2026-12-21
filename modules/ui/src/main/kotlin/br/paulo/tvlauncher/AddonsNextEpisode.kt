package br.paulo.tvlauncher

import br.paulo.tvlauncher.AddonsActivity.Companion.CODIGO_TOCAR
import br.paulo.tvlauncher.AddonsActivity.EpisodioDe
import br.paulo.tvlauncher.AddonsActivity.FonteDe
import br.paulo.tvlauncher.AddonsActivity.Linha
import br.paulo.tvlauncher.player.AddonsProtocolo
import br.paulo.tvlauncher.player.Conforto
import br.paulo.tvlauncher.resources.R

// Tocar uma fonte no nosso player e, no fim do episódio, a contagem do próximo (saiu de AddonsActivity.kt,
// fase 5 da refatoração G). O resultado do player continua em AddonsActivity.onActivityResult.

internal fun AddonsActivity.tocar(d: FonteDe, serie: AddonsProtocolo.Ficha?, video: AddonsProtocolo.Video?, nome: String) {
    pararContagem()
    tocandoFicha = serie; tocandoVideo = video; tocandoGrupo = d.f.grupoMaratona
    val id = video?.id ?: pilha.lastOrNull()?.item?.id ?: return
    val titulo = if (video != null) "$nome · ${getString(R.string.ad_episodio, video.episodio, video.titulo.ifBlank { "" + video.episodio })}" else nome
    val tipo = (serie?.item ?: pilha.lastOrNull()?.item)?.tipo ?: if (video != null) "series" else "movie"
    VodActivity.abrirAddon(this, CODIGO_TOCAR, d.f.url, titulo, chave(id), video != null, d.f.cabecalhos, tipo, id)
}

/** Fecha o nível das fontes e foca [prox] na lista de episódios da série. */
internal fun AddonsActivity.voltarParaSerie(f: AddonsProtocolo.Ficha, prox: AddonsProtocolo.Video) {
    while (pilha.size > 1 && pilha.last().video != null) pilha.removeAt(pilha.lastIndex)
    val nivel = pilha.last()
    if (nivel.ficha?.item?.id == f.item.id) nivel.foco = nivel.itens.indexOfFirst { ((it as? Linha)?.alvo as? EpisodioDe)?.v?.id == prox.id }
    desenhar(contagem(nivel))
}

/** "Próximo em N s": OK começa já; qualquer outra tecla cancela. */
internal fun AddonsActivity.contar(f: AddonsProtocolo.Ficha, prox: AddonsProtocolo.Video, resta: Int) {
    if (resta == Conforto.contagem(this)) voltarParaSerie(f, prox)
    val nome = prox.titulo.ifBlank { "" + prox.episodio }
    aviso.text = getString(R.string.rede_proximo_em, nome, resta)
    val r = Runnable { if (resta <= 1) seguir(f, prox) else contar(f, prox, resta - 1) }
    contando = r
    tela.postDelayed(r, 1000)
}

internal fun AddonsActivity.seguir(f: AddonsProtocolo.Ficha, prox: AddonsProtocolo.Video) {
    contando = null
    abrirFontes(f.item.nome, f.item.tipo, prox.id, f, prox, f.item, tocarGrupo = tocandoGrupo.takeIf { it.isNotBlank() } ?: "")
}

internal fun AddonsActivity.pararContagem() {
    val r = contando ?: return
    tela.removeCallbacks(r); contando = null
    pilha.lastOrNull()?.let { aviso.text = contagem(it) }
}
