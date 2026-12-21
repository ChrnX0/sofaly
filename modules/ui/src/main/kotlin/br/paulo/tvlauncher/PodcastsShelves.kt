package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.text.format.DateUtils
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.listen.CapaOuvir
import br.paulo.tvlauncher.listen.CruzOuvir
import br.paulo.tvlauncher.listen.EpisodeStatus
import br.paulo.tvlauncher.listen.IconeOuvir
import br.paulo.tvlauncher.listen.MeuJornal
import br.paulo.tvlauncher.listen.PodcastAssuntos
import br.paulo.tvlauncher.listen.PodcastBusca
import br.paulo.tvlauncher.listen.PodcastFeed
import br.paulo.tvlauncher.listen.Podcasts
import br.paulo.tvlauncher.player.BarraTempo
import br.paulo.tvlauncher.settings.Planos
import java.text.DateFormat
import java.util.Date
import java.util.Locale

// As prateleiras da tela Podcasts (a principal e a de um podcast aberto), a linha de cada episódio e os textos de
// duração e data. Saíram de PodcastsActivity.kt na fase 5 da refatoração G, sem mudar comportamento.

/**
 * O que a linha do episódio diz ([EpisodeStatus]). O do player segue o estado real dele (caça 03/12/2026, Sala:
 * pausado, o "Continuar" seguia "● Tocando agora"): pausado diz "Pausado" e quanto falta; o [aoMudarSom] remonta a
 * cada pausar/continuar, e parar ou chegar ao fim solta o episódio (volta a valer o gravado).
 */
internal fun PodcastsActivity.estadoEp(feed: String, ep: PodcastFeed.Episodio): Pair<String?, Float?> {
    val s = OuvirServico.instancia
    val doPlayer = s?.episodio?.let { it.feed == feed && it.ep.guid == ep.guid } == true
    val live = if (doPlayer && s != null) EpisodeStatus.Live(s.pausado, s.posicaoMs, s.duracaoMs) else null
    val st = EpisodeStatus.of(live, posicoes[Podcasts.chave(feed, ep.guid)])
    val texto = when (st.kind) {
        EpisodeStatus.Kind.PLAYING -> "● " + getString(R.string.ouv_tocando_agora)
        EpisodeStatus.Kind.PAUSED -> CruzLogica.juntar(getString(R.string.ouv_pausado), st.remainingMs.takeIf { it > 0 }?.let { faltamJunto(it) })
        EpisodeStatus.Kind.LISTENED -> "✓ " + getString(R.string.pod_ouvido).replaceFirstChar { it.titlecase(Locale.getDefault()) }
        EpisodeStatus.Kind.REMAINING -> faltamJunto(st.remainingMs)
        EpisodeStatus.Kind.DURATION -> duracaoEp(ep)
    }
    return texto to st.progress
}

internal fun PodcastsActivity.itemEp(prefixo: String, feed: String, ep: PodcastFeed.Episodio, comPodcast: Boolean): CruzOuvir.Item {
    val (estado, prog) = estadoEp(feed, ep)
    val nome = nomeDe(feed)
    return CruzOuvir.Item("$prefixo${Podcasts.chave(feed, ep.guid)}", ep.titulo,
        CruzLogica.linhas(if (comPodcast) nome else null, CruzLogica.juntar(quando(ep.dataMs), estado, if (ep.video) getString(R.string.pod_video) else null),
            resumo(ep.resumo)),
        capa = capaDe(feed, ep), cor = Estilo.GRAFITE_QUADRO, monograma = CapaOuvir.iniciais(nome), cobrir = true,
        progresso = prog, abrir = { tocar(feed, ep) }, opcoes = { menuEpisodio(feed, ep) })
}

/** A primeira frase (ou ~110 letras) do resumo do episódio, numa linha só. */
internal fun PodcastsActivity.resumo(t: String): String? {
    val limpo = t.replace(Regex("\\s+"), " ").trim()
    if (limpo.isEmpty()) return null
    return if (limpo.length <= 110) limpo else limpo.takeSafe(110).substringBeforeLast(' ') + "…"
}

internal fun PodcastsActivity.montarPrincipal(l: MutableList<CruzOuvir.Prateleira>) {
    // Meu jornal (21/11/2026): o episódio mais novo de cada podcast de notícias seguido, tocados em sequência.
    val jornal = MeuJornal.montar(feeds, posicoes, System.currentTimeMillis(), protegido)
    if (jornal.isNotEmpty()) {
        val min = jornal.sumOf { it.second.duracaoS } / 60
        l += CruzOuvir.Prateleira("jornal", getString(R.string.jor_titulo), IconeOuvir.Tipo.PODCAST,   // não o de Sugestões (mesmo ícone para duas coisas, Sala 24/11/2026)
            listOf(CruzOuvir.Item("jor:tudo", getString(R.string.jor_ouvir),
                CruzLogica.linhas(jornal.joinToString(" · ") { nomeDe(it.first) },
                    if (min > 0) getString(R.string.jor_min, min) else null),
                IconeOuvir.Tipo.CONTINUAR, abrir = { tocarJornal(jornal) })) +
                jornal.map { (feed, ep) -> itemEp("jor:", feed, ep, comPodcast = true) })
    }
    val cont = continuarLista()
    if (cont.isNotEmpty()) l += CruzOuvir.Prateleira("continuar", getString(R.string.pod_continuar), IconeOuvir.Tipo.CONTINUAR,
        cont.map { (feed, ep, _) -> itemEp("cont:", feed, ep, comPodcast = true) })
    val novos = novosLista()
    if (novos.isNotEmpty()) l += CruzOuvir.Prateleira("novos", getString(R.string.pod_novos), IconeOuvir.Tipo.NOVOS,
        novos.map { (feed, ep) -> itemEp("novo:", feed, ep, comPodcast = true) })
    resultados?.let { (titulo, lista) ->
        val visiveis = lista.filter { !(protegido && it.explicito) }
        l += CruzOuvir.Prateleira("res", titulo, if (deAssunto != null) IconeOuvir.Tipo.GENEROS else IconeOuvir.Tipo.BUSCAR,
            if (visiveis.isEmpty()) listOf(CruzOuvir.Item("res:nada", getString(textoVazio()), "", IconeOuvir.Tipo.BUSCAR))
            else visiveis.map { r ->
                val seguido = assinaturas.any { it.url == r.url }
                val temas = PodcastAssuntos.de(r.categorias.ifEmpty { feeds[r.url]?.categorias.orEmpty() })
                CruzOuvir.Item("busca:${r.url}", r.titulo,
                    CruzLogica.linhas(linhaAssuntos(temas), CruzLogica.juntar(r.autor.ifEmpty { null }, if (seguido) "✓ " + getString(R.string.ouv_seguindo) else null)),
                    capa = r.capa, cor = Estilo.GRAFITE_QUADRO, monograma = CapaOuvir.iniciais(r.titulo), cobrir = true,
                    abrir = { if (seguido) abrir(r.url) else adicionar(r.url) },
                    opcoes = temas.takeIf { it.isNotEmpty() }?.let { { menuParecidos(r.titulo, temas, seguido, r.url) } })
            })
    }
    // Com o modo infantil ou o controle dos pais, podcast marcado como explícito nem aparece.
    val meus = assinaturas.filter { !(protegido && it.explicito) }
    l += CruzOuvir.Prateleira("meus", getString(R.string.pod_meus), IconeOuvir.Tipo.MEUS,
        if (meus.isEmpty()) listOf(CruzOuvir.Item("meus:vazio", getString(R.string.ouv_sem_podcasts), getString(R.string.ouv_sem_podcasts_det), IconeOuvir.Tipo.MEUS,
            abrir = { cruz.ir("adicionar") }))
        else meus.map { a ->
            val f = feeds[a.url]
            val ultimo = f?.episodios?.firstOrNull()?.let { quando(it.dataMs) }?.let { getString(R.string.pod_ultimo, it) }
            val n = f?.episodios?.count { Podcasts.visivel(it, protegido) } ?: 0
            // O assunto vem primeiro, na linha de cima (opção C do Paulo, 21/11/2026): "Humor · Cultura".
            CruzOuvir.Item("pod:${a.url}", a.titulo,
                CruzLogica.linhas(linhaAssuntos(PodcastAssuntos.de(f?.categorias.orEmpty())), a.autor.ifEmpty { f?.autor },
                    CruzLogica.juntar(ultimo, if (n > 0) getString(R.string.ouv_n_episodios, n) else null)),
                capa = a.capa.ifEmpty { f?.capa.orEmpty() }, cor = Estilo.GRAFITE_QUADRO, monograma = CapaOuvir.iniciais(a.titulo),
                cobrir = true, abrir = { abrir(a.url) }, opcoes = { menuPodcast(a) })
        })
    // Os que vêm no app (18/11/2026): OK segue e abre o podcast, como um resultado de busca.
    val sug = sugestoesVisiveis()
    if (sug.isNotEmpty()) l += CruzOuvir.Prateleira("sugestoes", getString(R.string.pod_sugestoes), IconeOuvir.Tipo.EM_ALTA,
        sug.map { s ->
            CruzOuvir.Item("sug:${s.url}", s.titulo, CruzLogica.linhas(s.autor),
                capa = s.capa, cor = Estilo.GRAFITE_QUADRO, monograma = CapaOuvir.iniciais(s.titulo), cobrir = true,
                abrir = { adicionar(s.url) })
        })
    prateleiraAssuntos()?.let { l += it }
    // Buscar é do Pro (Paulo, 17/11/2026); seguir pelo endereço ou pelo OPML é do Básico.
    if (PodcastBusca.disponivel() && Planos.permite(this, Planos.Recurso.PODCAST_BUSCA)) {
        // Busca pelo servidor nosso (Podcast Index). A atribuição vai na explicação, como os termos pedem.
        l += CruzOuvir.Prateleira("buscar", getString(R.string.pod_procurar), IconeOuvir.Tipo.BUSCAR, listOf(
            CruzOuvir.Item("buscar", getString(R.string.pod_buscar), getString(R.string.pod_atribuicao), IconeOuvir.Tipo.BUSCAR, abrir = { pedirBusca() }),
            CruzOuvir.Item("em_alta", getString(R.string.pod_em_alta), getString(R.string.pod_atribuicao), IconeOuvir.Tipo.EM_ALTA, abrir = {
                procurar(getString(R.string.pod_em_alta)) { PodcastBusca.emAlta(Locale.getDefault().language) }
            })))
    }
    l += CruzOuvir.Prateleira("adicionar", getString(R.string.pod_adicionar), IconeOuvir.Tipo.ADICIONAR, listOf(
        CruzOuvir.Item("colar", getString(R.string.ouv_colar), getString(R.string.pod_colar_det), IconeOuvir.Tipo.ADICIONAR, abrir = { pedirEndereco() }),
        CruzOuvir.Item("opml_importar", getString(R.string.tvf_opml_importar), getString(R.string.tvf_de_onde), IconeOuvir.Tipo.NOVOS, abrir = { importarListaNaTv() }),
        CruzOuvir.Item("opml_exportar", getString(R.string.tvf_opml_exportar), getString(R.string.tvf_de_onde), IconeOuvir.Tipo.MEUS, abrir = { exportarListaNaTv() }),
        CruzOuvir.Item("celular", getString(R.string.pod_pelo_celular), getString(R.string.pod_pelo_celular_det), IconeOuvir.Tipo.CELULAR, abrir = {
            AvisoTv.rapido(this, getString(R.string.pod_pelo_celular), getString(R.string.pod_pelo_celular_det), 8)
        })))
}

internal fun PodcastsActivity.montarPodcast(url: String, l: MutableList<CruzOuvir.Prateleira>) {
    val a = assinaturas.firstOrNull { it.url == url }
    val f = feeds[url]
    val nome = a?.titulo ?: f?.titulo ?: url
    val eps = f?.episodios.orEmpty().filter { Podcasts.visivel(it, protegido) }.take(100)
    l += CruzOuvir.Prateleira("eps", nome, IconeOuvir.Tipo.EPISODIOS,
        if (eps.isEmpty()) listOf(CruzOuvir.Item("ep:nada", getString(R.string.pod_sem_episodios), "", IconeOuvir.Tipo.EPISODIOS))
        else eps.map { itemEp("ep:", url, it, comPodcast = false) })
    val sobre = ArrayList<CruzOuvir.Item>()
    val descricao = f?.descricao?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
    sobre += CruzOuvir.Item("sobre", nome, CruzLogica.linhas(a?.autor?.ifEmpty { null } ?: f?.autor, descricao.takeSafe(220)),
        capa = a?.capa?.ifEmpty { null } ?: f?.capa.orEmpty(), cor = Estilo.GRAFITE_QUADRO, monograma = CapaOuvir.iniciais(nome), cobrir = true)
    if (a != null) sobre += CruzOuvir.Item("remover", getString(R.string.pod_remover), getString(R.string.ouv_remover_det), IconeOuvir.Tipo.SAIR,
        abrir = { remover(a) })
    l += CruzOuvir.Prateleira("sobre", getString(R.string.ouv_sobre), IconeOuvir.Tipo.MEUS, sobre)
}

// ---------------------------------------------------------------- textos

/** "58 min", "1 h 02". */
// O formato único do app (BarraTempo.duracao), sem quebrar no meio: "faltam 2 h 57" saía sem "min" e com o "57"
// sozinho na linha de baixo, e a HOME dizia "faltam 2 h 57 min" do mesmo episódio (Sala, 24/11/2026).
internal fun PodcastsActivity.duracaoCurta(ms: Long): String = BarraTempo.duracao(ms).replace(' ', '\u00A0')

/** "faltam 2 h 57 min" inteiro numa linha só: a quebra cai antes do "faltam", nunca no meio (teste 100%, #56). */
internal fun PodcastsActivity.faltamJunto(ms: Long): String = BarraTempo.faltam(this, BarraTempo.duracao(ms)).replace(' ', '\u00A0')

internal fun PodcastsActivity.duracaoEp(ep: PodcastFeed.Episodio): String? = if (ep.duracaoS > 0) duracaoCurta(ep.duracaoS * 1000L) else null

internal fun PodcastsActivity.quando(ms: Long): String? {
    if (ms <= 0) return null
    return when {
        DateUtils.isToday(ms) -> getString(R.string.pod_hoje)
        DateUtils.isToday(ms + DateUtils.DAY_IN_MILLIS) -> getString(R.string.pod_ontem)
        else -> DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(Date(ms))
    }
}
