package br.paulo.tvlauncher

import br.paulo.tvlauncher.MidiaRedeActivity.FotosNoProtetor
import br.paulo.tvlauncher.MidiaRedeActivity.Linha
import br.paulo.tvlauncher.MidiaRedeActivity.Nivel
import br.paulo.tvlauncher.MidiaRedeActivity.Origem
import br.paulo.tvlauncher.home.IconeMidia
import br.paulo.tvlauncher.panel.FotosRede
import br.paulo.tvlauncher.panel.Upnp
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.SettingsHost

// "Usar estas fotos no protetor" numa pasta de PC/NAS ou Nextcloud da [MidiaRedeActivity].
// Saiu de MidiaRedeActivity.kt (fase 5 da refatoração G) sem mudar comportamento.


/**
 * Pasta com fotos de um PC/NAS (SMB) ou Nextcloud (WebDAV): a 1ª linha põe essas fotos no protetor de tela, ou tira,
 * se já for a pasta escolhida. As fotos são copiadas para a TV (FotosRede.kt), então o protetor não depende do PC.
 */
internal fun MidiaRedeActivity.linhaFotos(origem: Origem, id: String, nome: String, entradas: List<Upnp.Entrada>): List<Linha> {
    val (conta, tipo) = when (origem) {
        is Origem.Pasta -> if (origem.c.tipo in FotosRede.TIPOS_ACEITOS) origem.c.id to origem.c.tipo else return emptyList()
        is Origem.Dav -> origem.c.id to ContaMidia.WEBDAV
        else -> return emptyList()
    }
    val n = FotosRede.fotosDa(entradas).size
    if (n == 0) return emptyList()
    return listOf(linhaFotos(FotosNoProtetor(FotosRede.Origem(conta, tipo, id, nome), n)))
}

internal fun MidiaRedeActivity.linhaFotos(f: FotosNoProtetor): Linha {
    val usando = FotosRede.origem(this)?.let { it.conta == f.origem.conta && it.caminho == f.origem.caminho } == true
    return Linha(IconeMidia.Tipo.FOTO, getString(if (usando) R.string.rede_fotos_parar else R.string.rede_fotos_usar),
        resources.getQuantityString(R.plurals.rede_fotos_sub, f.quantas, f.quantas), null, f)
}

internal fun MidiaRedeActivity.alternarFotos(pos: Int, f: FotosNoProtetor) {
    val usando = FotosRede.origem(this)?.let { it.conta == f.origem.conta && it.caminho == f.origem.caminho } == true
    FotosRede.escolher(this, if (usando) null else f.origem)
    // "Usar estas fotos no protetor" (teste 100%, 24/11/2026): o protetor só mostra fotos com o Fundo do protetor em
    // "Fotos e vídeos passando"; sem isto a escolha ficava guardada e a tela continuava igual.
    if (!usando) br.paulo.tvlauncher.screensaver.SleepingHome.setBackground(this, br.paulo.tvlauncher.screensaver.SleepingHome.BG_PHOTOS)
    val nivel = pilha.lastOrNull() ?: return
    pilha[pilha.lastIndex] = Nivel(nivel.titulo, nivel.origem, nivel.itens.toMutableList().also { it[pos] = linhaFotos(f) }, pos, nivel.lidos)
    // Com a home que só escurece (o padrão) o descanso não abre na HOME e as fotos não apareciam ali, mas a tela dizia
    // que estavam em uso (caça 03/12/2026; o painel já avisava, PanelScreensaver.homeEscurece). Pergunta se troca o
    // modo: a escolha é da casa, nada muda sozinho.
    if (!usando && SettingsHost.homeDims(this)) { perguntarModoDasFotos(); return }
    desenhar(getString(if (usando) R.string.rede_fotos_paradas else R.string.rede_fotos_usando))
}

/** As fotos foram escolhidas com a home em "vai escurecendo": trocar para o descanso de tela ou manter (e dizer onde aparecem). */
internal fun MidiaRedeActivity.perguntarModoDasFotos() {
    val modo = getString(R.string.sh_modo); val escurecer = getString(R.string.sh_modo_escurecer); val descanso = getString(R.string.sh_modo_descanso)
    Estilo.lista(this, getString(R.string.net_photos_dim_title),
        listOf(getString(R.string.net_photos_dim_switch, descanso), getString(R.string.net_photos_dim_keep, escurecer)),
        rodape = getString(R.string.net_photos_dim_text, modo, escurecer, descanso),
        // Manter ou VOLTAR: as fotos ficam escolhidas e a tela diz onde elas aparecem.
        aoFechar = { if (!isDestroyed && SettingsHost.homeDims(this)) desenhar(getString(R.string.net_photos_dim_kept)) }) { i ->
        if (i == 0) { SettingsHost.setHomeDims(this, false); desenhar(getString(R.string.rede_fotos_usando)) }
    }
}
