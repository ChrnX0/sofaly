package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.content.Intent
import br.paulo.tvlauncher.BuscaActivity.Dados
import br.paulo.tvlauncher.BuscaActivity.Grupo
import br.paulo.tvlauncher.BuscaActivity.Item
import br.paulo.tvlauncher.alarm.Lembretes
import br.paulo.tvlauncher.home.BibliotecaUnica
import br.paulo.tvlauncher.panel.TodayOnTv
import br.paulo.tvlauncher.player.Idioma
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.search.BuscaOutrosApps
import br.paulo.tvlauncher.search.BuscaUnica
import br.paulo.tvlauncher.settings.Extras

// Resultados da busca única (fase 5 da refatoração G, saídos de BuscaActivity.kt sem mudar comportamento): os grupos
// do que a pessoa digitou, os programas do guia e o "Hoje na TV" da caixa vazia.

internal fun BuscaActivity.resultados(d: Dados, termo: String): List<Grupo> {
    val grupos = ArrayList<Grupo>()
    // Elevação 3.11: o que a frase pede vem primeiro ("desligar em 30", "wifi visita", "letra maior"). Só com o OK.
    fazer(d, termo)?.let { grupos += Grupo(getString(R.string.elv_bf_fazer), listOf(it)) }
    // Letra errada só vale quando nada bate certo em canal, guia, filme, série ou app (BuscaUnica.algumBateCerto).
    val tol = !BuscaUnica.algumBateCerto(termo, d.iCanais.asSequence().map { it.norm } + d.titulos.keys.asSequence() +
        d.iFilmes.asSequence().map { it.norm } + d.iSeries.asSequence().map { it.norm } + d.iApps.asSequence().map { it.norm } +
        d.iBiblioteca.asSequence().map { it.norm })
    val canais = BuscaUnica.filtrarIndice(d.iCanais, termo, tolerante = tol).first
    if (canais.isNotEmpty()) grupos += Grupo(getString(R.string.bu_canais), canais.map { c -> Item(c.nome, getString(R.string.bu_canal_n, c.numero)) { tocar(c.id, c.nome) } })
    val progs = programas(d, termo, tol)
    if (progs.isNotEmpty()) grupos += Grupo(getString(R.string.bu_no_guia), progs)
    // Elevação 7.1: biblioteca única. Lista, pastas, servidores, nuvens e addons juntos: cada título uma vez, com as
    // fontes embaixo (a melhor primeiro, com ▶) e o OK abrindo a melhor. Só junta o que bateu com o termo (rápido).
    val (filmes, total) = BuscaUnica.filtrarIndice(d.iFilmes, termo, max = 40, tolerante = tol)
    val (series, totalSeries) = BuscaUnica.filtrarIndice(d.iSeries, termo, max = 40, tolerante = tol)
    val daCasa = BuscaUnica.filtrarIndice(d.iBiblioteca, termo, max = 60, tolerante = tol).first
    val unicos = BibliotecaUnica.juntar(filmes.map { f ->
        BibliotecaUnica.Fonte(BibliotecaUnica.Origem.LISTA, f.grupo, f.nome, f.ano, false, f.tmdb,
            qualidade = BibliotecaUnica.qualidadeDoNome(f.nome + " " + f.grupo), versao = Idioma.versao(f.nome, f.grupo), abrir = f.nome)
    } + series.map { s ->
        BibliotecaUnica.Fonte(BibliotecaUnica.Origem.LISTA, s.grupo, s.nome, s.ano, true, s.tmdb,
            qualidade = BibliotecaUnica.qualidadeDoNome(s.nome + " " + s.grupo), versao = Idioma.versao(s.nome, s.grupo), abrir = s.nome)
    } + daCasa, d.preferida)
    val uFilmes = unicos.filter { !it.serie }.take(BuscaUnica.MAX_POR_GRUPO)
    if (uFilmes.isNotEmpty()) {
        grupos += Grupo(getString(R.string.home_card_filmes), uFilmes.map { itemUnico(it) } +
            if (total > 0) listOf(Item(getString(R.string.bu_ver_filmes, total), getString(R.string.bu_ver_filmes_det)) { catalogo(FilmesActivity::class.java, termo) }) else emptyList())
    }
    val uSeries = unicos.filter { it.serie }.take(BuscaUnica.MAX_POR_GRUPO)
    if (uSeries.isNotEmpty()) {
        grupos += Grupo(getString(R.string.home_card_series), uSeries.map { itemUnico(it) } +
            if (totalSeries > 0) listOf(Item(getString(R.string.bu_ver_series, totalSeries), getString(R.string.bu_ver_series_det)) { catalogo(SeriesActivity::class.java, termo) }) else emptyList())
    }
    val apps = BuscaUnica.filtrarIndice(d.iApps, termo, tolerante = tol).first
    if (apps.isNotEmpty()) grupos += Grupo("Apps", apps.map { (pacote, nome) -> Item(nome, "App") { abrirApp(pacote) } })
    // Elevação 3.11: rádios favoritas, ajuda e (com Jellyfin/Plex) os arquivos da rede.
    val radios = BuscaUnica.filtrar(d.radios, termo, max = 4, tolerante = tol) { it.nome }
    if (radios.isNotEmpty()) grupos += Grupo(getString(R.string.elv_bf_radios), radios.map { r ->
        Item(r.nome, getString(R.string.elv_bf_radio_fav)) { abrirRadio(r.nome) }
    })
    val ajuda = BuscaUnica.filtrar(d.ajuda, termo, max = 3, tolerante = tol) { it.second }
    if (ajuda.isNotEmpty()) grupos += Grupo(getString(R.string.elv_bf_ajuda), ajuda.map { (i, nome) ->
        Item(nome, getString(R.string.elv_bf_ajuda_det)) {
            AbrirOuAvisar.tela(this, Intent(this, AjudaActivity::class.java).putExtra(AjudaActivity.EXTRA_TOPICO, i))
        }
    })
    val pods = BuscaUnica.filtrar(d.podcasts, termo, max = 4, tolerante = tol) { it.titulo }
    if (pods.isNotEmpty()) grupos += Grupo(getString(R.string.pod_meus), pods.map { a ->
        Item(a.titulo, a.autor.ifBlank { getString(R.string.pod_titulo) }) {
            AbrirOuAvisar.tela(this, TvScreens.intent(this, TvScreens.PODCASTS).putExtra(TvScreens.PODCASTS_EXTRA_FEED, a.url))
        }
    })
    val maisLonge = ArrayList<Item>()
    // Brainstorm item 13: o termo também procura nos ajustes (abre a busca das Configurações já com ele).
    if (termo.length >= 3) maisLonge += Item(getString(R.string.elv_bf_procurar_ajustes, termo), getString(R.string.elv_bf_procurar_ajustes_det)) {
        AbrirOuAvisar.tela(this, TvScreens.intent(this, TvScreens.CONFIG).putExtra(TvScreens.SEARCH_EXTRA, termo))
    }
    if (termo.length >= 3) maisLonge += Item(getString(R.string.elv_bf_procurar_radio, termo), getString(R.string.elv_bf_procurar_radio_det)) { abrirRadio(termo) }
    if (termo.length >= 2 && d.temServidorMidia) maisLonge += Item(getString(R.string.elv_bf_procurar_rede, termo), getString(R.string.elv_bf_procurar_rede_det)) {
        AbrirOuAvisar.tela(this, TvScreens.intent(this, TvScreens.NETWORK_MEDIA).putExtra(TvScreens.SEARCH_EXTRA, termo))
    }
    if (maisLonge.isNotEmpty()) grupos += Grupo(getString(R.string.elv_bf_procurar), maisLonge)
    // Ideia 14: no fim, continuar a busca no Google TV, YouTube, Netflix e Prime Video (só os instalados). Mesma linha dos apps.
    val outros = BuscaOutrosApps.montar(termo, d.instalados)
    if (outros.isNotEmpty()) grupos += Grupo(getString(R.string.bu_outros_apps), outros.map { p ->
        Item(getString(when (p.destino.chave) {
            "googletv" -> R.string.bu_outro_googletv
            "youtube" -> R.string.bu_outro_youtube
            "netflix" -> R.string.bu_outro_netflix
            else -> R.string.bu_outro_prime
        }, p.termo), getString(R.string.bu_outro_det)) { procurarEm(p) }
    })
    return grupos
}

/**
 * Programas do guia guardado (próximas 24 h) com o termo no título. Agora: OK assiste; depois: OK marca o lembrete.
 * Acha os títulos no índice já normalizado e só então pede ao banco os programas desses títulos. O mesmo programa em
 * vários canais vira uma linha ("+7 canais").
 */
internal fun BuscaActivity.programas(d: Dados, termo: String, tol: Boolean = true): List<Item> {
    val agora = System.currentTimeMillis()
    val p = BuscaUnica.palavras(termo)
    val quero = d.titulos.entries.mapNotNull { (n, t) -> BuscaUnica.pontosNorm(n, p, tolerante = tol)?.let { pts -> Triple(t, pts, n.length) } }
        .sortedWith(compareBy({ it.second }, { it.third })).take(100).flatMap { it.first }
    if (quero.isEmpty()) return emptyList()
    val porGuia = d.canais.filter { it.guiaId.isNotEmpty() }.groupBy { it.guiaId }
    val achados = ArrayList<Lembretes.Candidato>()
    PlayerCarga.programasDoGuia(this, quero, agora - 6 * 3_600_000L, agora + BuscaUnica.HORIZONTE_PROGRAMAS_MS) { prog ->
        if (prog.fim <= agora || achados.size >= 400) return@programasDoGuia
        porGuia[prog.guiaId]?.minByOrNull { it.numero }?.let { c -> achados += Lembretes.Candidato(c.id, c.nome, c.numero, prog) }
    }
    val melhores = BuscaUnica.filtrar(BuscaUnica.agrupar(achados), termo, max = BuscaUnica.MAX_POR_GRUPO, tolerante = tol) { it.first.programa.titulo }
    return melhores.sortedBy { it.first.programa.inicio }.map { (c, outros) ->
        itemPrograma(c, agora, if (outros > 0) "+" + resources.getQuantityString(R.plurals.bu_canais_n, outros, outros) else null)
    }
}

internal fun BuscaActivity.itemPrograma(c: Lembretes.Candidato, agora: Long, motivo: String? = null): Item {
    val p = c.programa
    val quando = if (p.inicio <= agora) getString(R.string.bu_agora) else TimeText.clock(p.inicio)
    val sub = listOfNotNull(quando, "${c.canalNome} (${c.numero})", motivo).joinToString(" · ")
    return Item(p.titulo, sub) {
        if (p.inicio <= System.currentTimeMillis()) tocar(c.canalId, c.canalNome)
        else Fundo.rodar("busca-lembrete") {
            val canal = dados?.canais?.firstOrNull { it.id == c.canalId } ?: return@rodar
            val sim = LembretesTv.alternar(applicationContext, canal, p)
            ui.post {
                if (sim == null) AvisoTv.rapido(applicationContext, p.titulo, getString(R.string.bc_nao_gravou))
                else AvisoTv.rapido(applicationContext, getString(if (sim) R.string.bu_lembrete_sim else R.string.bu_lembrete_nao), "${p.titulo}, ${TimeText.clock(p.inicio)}")
            }
        }
    }
}

internal fun BuscaActivity.hoje(d: Dados): List<Grupo> {
    if (!Extras.ligado(this, Extras.Chave.HOJE_NA_TV)) return emptyList()
    // Mesma fonte do /api/today (painel e celular): o que dá para continuar, os apps de costume e a
    // agenda de hoje. Sem guia de IPTV a busca vazia ainda mostra o dia da casa, não uma tela em branco.
    return listOfNotNull(guiaDeHoje(d)) + diaDaCasa()
}

/** O que passa hoje nos canais que interessam (favoritos, recentes, Meu time); null sem guia ou sem sugestão. */
private fun BuscaActivity.guiaDeHoje(d: Dados): Grupo? {
    val agora = System.currentTimeMillis()
    val meuTime = LembretesTv.palavras(this)
    val favoritos = PlayerArmazem.favoritos(this)
    val recentes = PlayerArmazem.recentes(this)
    val interessa = favoritos + recentes
    // Só os canais que podem render sugestão (favoritos, recentes) ou, com o Meu time, todos.
    val porGuia = d.canais.filter { it.guiaId.isNotEmpty() && (meuTime.isNotEmpty() || it.id in interessa) }.groupBy { it.guiaId }
    if (porGuia.isEmpty()) return null
    val itens = ArrayList<Lembretes.Candidato>()
    PlayerCarga.varrerGuia(this, agora - 6 * 3_600_000L, agora + BuscaUnica.JANELA_HOJE_MS) { p ->
        if (p.fim <= agora) return@varrerGuia
        val canais = porGuia[p.guiaId] ?: return@varrerGuia
        val c = canais.minByOrNull { it.numero } ?: return@varrerGuia
        if (c.id !in interessa && meuTime.none { Lembretes.casa(p.titulo, it) }) return@varrerGuia
        itens += Lembretes.Candidato(c.id, c.nome, c.numero, p)
    }
    val sug = BuscaUnica.hojeNaTv(itens.asSequence(), agora, meuTime, favoritos, recentes)
    if (sug.isEmpty()) return null
    return Grupo(getString(R.string.bu_hoje_tv), sug.map { s ->
        itemPrograma(Lembretes.Candidato(s.canalId, s.canalNome, s.numero, s.programa), agora, when (s.motivo) {
            // BuscaUnica (lógica pura) devolve o motivo em português; aqui ele sai no idioma da TV.
            "Meu time" -> getString(R.string.bu_motivo_time)
            "Canal favorito" -> getString(R.string.bu_motivo_favorito)
            "Você assistiu" -> getString(R.string.bu_motivo_assistiu)
            else -> s.motivo
        })
    })
}

/** Continuar, apps de costume e agenda: cada parte falha sozinha (runCatching) sem derrubar as outras. */
private fun BuscaActivity.diaDaCasa(): List<Grupo> {
    val app = applicationContext
    // Abrir passa pelo mesmo TodayOnTv.lancar do painel: um caminho só, a mesma regra de pacote válido.
    fun abrir(id: String): () -> Unit = { Fundo.rodar("busca-hoje") { TodayOnTv.lancar(app, id) } }
    val continuar = runCatching { TodayOnTv.continuar(app) }.getOrDefault(emptyList())
        .map { c -> Item(c.titulo, c.detalhe, abrir(c.id)) }
    // Quatro apps bastam para a busca vazia (Hick): o resto está a uma tecla, na fileira da HOME.
    val apps = runCatching { TodayOnTv.apps(app) }.getOrDefault(emptyList()).take(4)
        .map { (pkg, nome) -> Item(nome, "", abrir("app:$pkg")) }
    val agenda = runCatching { TodayOnTv.agenda(app) }.getOrDefault(emptyList())
        .map { e -> Item(e.titulo, if (e.diaInteiro) getString(R.string.cal_dia_todo) else TimeText.clock(e.inicio)) { AbrirOuAvisar.tela(this, TvScreens.intent(this, TvScreens.CALENDAR)) } }
    return listOfNotNull(
        continuar.takeIf { it.isNotEmpty() }?.let { Grupo(getString(R.string.tvm_k_continuar), it) },
        apps.takeIf { it.isNotEmpty() }?.let { Grupo(getString(R.string.cruz_aplicativos), it) },
        agenda.takeIf { it.isNotEmpty() }?.let { Grupo(getString(R.string.rec_agenda), it) },
    )
}
