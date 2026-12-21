package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.jogosNaCruz
import br.paulo.tvlauncher.quando
import br.paulo.tvlauncher.metaFicha
import br.paulo.tvlauncher.faltaSerie
import br.paulo.tvlauncher.linhasApp
import br.paulo.tvlauncher.linhasCentral
import br.paulo.tvlauncher.pendrivesCruz
import br.paulo.tvlauncher.faltaPodcast
import br.paulo.tvlauncher.epLegivel
import br.paulo.tvlauncher.subApp
import br.paulo.tvlauncher.abrirCatalogo
import br.paulo.tvlauncher.abrirTv
import br.paulo.tvlauncher.icApp
import br.paulo.tvlauncher.icCruz
import br.paulo.tvlauncher.AddonsActivity
import br.paulo.tvlauncher.LiveTvListActivity
import br.paulo.tvlauncher.FilmesActivity
import br.paulo.tvlauncher.JogosActivity
import br.paulo.tvlauncher.MidiaRedeActivity
import br.paulo.tvlauncher.PodcastsActivity
import br.paulo.tvlauncher.RadioActivity
import br.paulo.tvlauncher.SeriesActivity
import android.content.Intent
import android.util.Log
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.player.AddonsTv
import br.paulo.tvlauncher.screensaver.PluginCartao

/**
 * Os quatro mundos da cruz (refatoração G, 14/12/2026: saíram da atualizarCruz em HomeCrossRefresh.kt sem mudar nada).
 * Cada um monta os itens com o que a [MontagemCruz] já preparou e põe o mundo em [MontagemCruz.cats] pela [MontagemCruz.mundo].
 */

/** Assistir: TV, TV oficial, Séries, Filmes, Para ver, outros apps, Na rede, Addons, plugins e apps de vídeo. */
internal fun MontagemCruz.assistirNaCruz() { with(a) {
    // Assistir: os cards de hoje (TV, Séries, Filmes, Na rede, Addons, plugins), cada um só se o recurso existe.
    val assistir = ArrayList<HomeCruz.Item>()
    if (continuarCruz.temTv) assistir += HomeCruz.Item("tv", getString(R.string.home_card_tv),
        (continuarCruz.ultimoTv?.let { linhasTvCruz(it, programa, agora, comPrograma = true) } ?: getString(R.string.home_destaque_tv_sub)).split("\n").let { l ->
            // O jogo do seu time (HomeCards, chave CARTAO_PLACAR) logo depois do canal: as linhas param em 4.
            CruzLogica.linhas(l.first(), extrasCruz.jogo?.let { getString(R.string.hc_seu_time, it) }, *l.drop(1).toTypedArray()) },
        icCruz("tv", IconeCruz.Tipo.TV), { abrirTv() }, progresso = noAr,
        situacao = situacaoTv(programa?.titulo, programa?.let { linhaAgoraTv(it, agora, comPrograma = true) }))
    // TV ao vivo oficial (02/12/2026): a live que a própria emissora publica, com "ao vivo / fora do ar" (LiveTvListActivity).
    // Um card de TV só (14/12/2026, Paulo): com conta de IPTV a TV ao vivo oficial entra pela coluna da TV no player
    // (linha "TV ao vivo oficial"); sem conta, este card é a porta dela.
    // Fora do modo infantil: são emissoras de notícia, fora das categorias marcadas pelos pais (caça 02/12/2026).
    // Fora da versão da Play: o catálogo oficial está desligado lá (PlayPolicy.Power.OFFICIAL_CATALOG; play-test 484734
    // mostrava o card, caça 03/12/2026).
    if (!continuarCruz.temTv && !continuarCruz.infantil && br.paulo.tvlauncher.player.CatalogoOficialConfig.existe()) assistir += HomeCruz.Item("tv-oficial", getString(R.string.live_tv_title), getString(R.string.live_tv_sub),
        icCruz("tv-oficial", IconeCruz.Tipo.TV), { startActivity(Intent(this, LiveTvListActivity::class.java)) })
    if (continuarCruz.temVod) {
        assistir += HomeCruz.Item("series", getString(R.string.home_card_series),
            precisa ?: capasDaHome.fichaSerie?.let { f -> CruzLogica.linhas(f.titulo, CruzLogica.juntar(epLegivel(f.episodio), faltaSerie(f)), metaFicha(f, serie = true), f.genero) }
                ?: getString(R.string.home_destaque_series),
            icCruz("series", IconeCruz.Tipo.SERIES), { abrirCatalogo(SeriesActivity::class.java) },
            progresso = capasDaHome.fichaSerie?.takeIf { precisa == null }?.let { visto(it, serie = true) },
            situacao = capasDaHome.fichaSerie?.takeIf { precisa == null }?.let { f ->
                situacaoParou(epLegivel(f.episodio), visto(f, serie = true), faltaSerie(f), CruzLogica.juntar(epLegivel(f.episodio), faltaSerie(f)), "series") })
        assistir += HomeCruz.Item("filmes", getString(R.string.home_card_filmes),
            precisa ?: capasDaHome.fichaFilme?.let { f -> CruzLogica.linhas(f.titulo, metaFicha(f, serie = false), f.genero, faltaFilme(f)) }
                ?: getString(R.string.home_destaque_filmes),
            icCruz("filmes", IconeCruz.Tipo.FILMES), { abrirCatalogo(FilmesActivity::class.java) },
            progresso = capasDaHome.fichaFilme?.takeIf { precisa == null }?.let { visto(it, serie = false) },
            situacao = capasDaHome.fichaFilme?.takeIf { precisa == null }?.let { f -> situacaoParou(null, visto(f, serie = false), faltaFilme(f), faltaFilme(f), "filmes") })
    }
    // "Para ver" (#1583): o último marcado e quantos esperam; OK abre a lista (Interesses) de Filmes ou Séries.
    capasDaHome.paraVer?.takeIf { continuarCruz.temVod && CruzOnda3.ligado(this, CruzOnda3.CHAVE_PARAVER) }?.let { pv ->
        assistir += HomeCruz.Item("paraver", getString(R.string.cruz_paraver),
            CruzLogica.linhas(pv.titulo, getString(R.string.cruz_paraver_n, pv.total)),
            icCruz("paraver", IconeCruz.Tipo.SOFA), { abrirCatalogo(if (pv.serie) SeriesActivity::class.java else FilmesActivity::class.java, paraVer = true) })
    }
    // "Continuar assistindo" dos outros apps (Watch Next): o primeiro que parou no meio e a barra de quanto já viu; OK abre o app.
    capasDaHome.outros?.takeIf { CruzOnda3.ligado(this, CruzOnda3.CHAVE_OUTROS) }?.let { o ->
        assistir += HomeCruz.Item("outros", getString(R.string.rede_continuar),
            CruzLogica.linhas(o.cartao.programa.titulo, o.app), icCruz("outros", IconeCruz.Tipo.ASSISTIR), { abrir(o.cartao.programa.pacote) },
            progresso = o.cartao.progresso.takeIf { it >= 0 }?.let { it / 100f })
    }
    val pendrives = pendrivesCruz()
    assistir += HomeCruz.Item("rede", getString(R.string.home_card_rede),
        CruzLogica.linhas(getString(R.string.home_destaque_rede), *pendrives.map { getString(R.string.cruz_pendrive, it) }.toTypedArray()),
        icCruz("rede", IconeCruz.Tipo.REDE), { abrirCatalogo(MidiaRedeActivity::class.java) },
        situacao = pendrives.takeIf { it.isNotEmpty() }?.let { pd ->
            CruzLogica.Situacao(getString(R.string.cruz_canto_conectado), pd.joinToString(" · "), "rede", pd.map { getString(R.string.cruz_pendrive, it) }) })
    if (AddonsTv.instalados(this).isNotEmpty()) assistir += HomeCruz.Item("addons", getString(R.string.ad_titulo),
        CruzLogica.linhas(getString(R.string.ad_destaque), getString(R.string.cruz_addons_n, AddonsTv.instalados(this).size)), icCruz("addons", IconeCruz.Tipo.ADDONS), { abrirCatalogo(AddonsActivity::class.java) })
    assistir += itensDePlugin(PluginCartao.Mundo.WATCH)
    assistir += appsDe(CruzLogica.Categoria.ASSISTIR)   // YouTube, Netflix… (movidos ou pelo tipo do app)
    mundo(CruzLogica.Categoria.ASSISTIR, R.string.cruz_assistir, IconeCruz.Tipo.ASSISTIR, comContinuar(CruzLogica.Categoria.ASSISTIR, assistir))
} }

/** Ouvir: rádio, podcasts, plugins e apps de música. */
internal fun MontagemCruz.ouvirNaCruz() { with(a) {
    // Ouvir: as rádios (catálogo mundial, sem conta) e os podcasts (plano Básico, Paulo 17/11/2026).
    val ouvir = listOf(
        HomeCruz.Item("radio", getString(R.string.cruz_radio),
            CruzLogica.linhas(tocando.ouvindoCruz?.takeIf { it.first == "radio" }?.let { getString(R.string.cruz_tocando, it.second) } ?: precisa ?: getString(R.string.cruz_radio_sub),
                continuarCruz.radio?.let { (r, q) -> CruzLogica.juntar(getString(R.string.cruz_por_ultimo, r.nome), quando(q)) }),
            icCruz("radio", IconeCruz.Tipo.RADIO), {
            try { startActivity(Intent(this, RadioActivity::class.java)) }
            catch (e: Exception) { Log.w("TvLauncher.Cruz", "rádio não abriu: ${e.javaClass.simpleName}"); cruz?.naoAbriu() }
        }, situacao = situacaoTocando("radio")),
        HomeCruz.Item("podcasts", getString(R.string.pod_titulo),
            CruzLogica.linhas(tocando.ouvindoCruz?.takeIf { it.first == "podcast" }?.let { getString(R.string.cruz_tocando, it.second) } ?: precisa ?: getString(R.string.ra_podcasts_det),
                continuarCruz.podcast?.let { p -> CruzLogica.juntar(p.titulo, faltaPodcast(p)) },
                continuarCruz.assinados.takeIf { it > 0 }?.let { getString(R.string.cruz_podcasts_n, it) }),
            icCruz("podcasts", IconeCruz.Tipo.PODCASTS), {
            try { startActivity(Intent(this, PodcastsActivity::class.java)) }
            catch (e: Exception) { Log.w("TvLauncher.Cruz", "podcasts não abriram: ${e.javaClass.simpleName}"); cruz?.naoAbriu() }
        },
            // A barra de progresso embaixo do card, como no "Continuar": a linha dizia "8% · faltam 20 min" e o card não
            // mostrava nada (pente fino na Sala, 30/11/2026).
            progresso = continuarCruz.podcast?.let { fracaoPodcast(it) },
            situacao = situacaoTocando("podcast") ?: continuarCruz.podcast?.let { p ->
            situacaoParou(p.titulo, fracaoPodcast(p), faltaPodcast(p), CruzLogica.juntar(p.titulo, faltaPodcast(p)), "podcasts") })) +
        itensDePlugin(PluginCartao.Mundo.LISTEN) + appsDe(CruzLogica.Categoria.OUVIR)
    mundo(CruzLogica.Categoria.OUVIR, R.string.cruz_ouvir, IconeCruz.Tipo.OUVIR, comContinuar(CruzLogica.Categoria.OUVIR, ouvir))
} }

/** Jogar: a Central e os jogos instalados (só com o card ligado). */
internal fun MontagemCruz.jogarNaCruz() { with(a) {
    // Jogar (18/11/2026, pedido do dono: "Jogos" e "Sofá" abriam a mesma tela): a Central de jogos no topo (o painel com
    // controles, turma do Discord, rede e recentes) e cada jogo instalado, do jogado por último ao mais antigo.
    val jogos = ArrayList<HomeCruz.Item>()
    if (JogosTv.cardLigado(this)) {
        jogos += HomeCruz.Item("central", getString(R.string.cruz_central), linhasCentral(), icCruz("central", IconeCruz.Tipo.CENTRAL),
            { abrirCatalogo(JogosActivity::class.java) })
        val doJogo = jogosNaCruz().associateBy { it.pacote }
        val fixosJogo = fixadosCruz()
        for (p in arrumar(CruzLogica.Categoria.JOGAR, CruzLogica.ordenarApps(doJogo.keys.sorted(), ultimoUso, emptyMap(), fixosJogo),
                doJogo.mapValues { nomeApp(it.key, it.value.nome) }, fixosJogo)) doJogo.getValue(p).let { app ->
            val nome = nomeApp(p, app.nome)
            jogos += HomeCruz.Item("app:$p", nome,
                CruzLogica.linhas(subApp(p, nome), quando(ultimoUso[p])?.let { getString(R.string.cruz_jogado, it) }),
                icApp(app), { abrir(p) }, opcoes = { menuAppCruz(p) }, progresso = progressoDoApp(p))
        }
        jogos += itensDePlugin(PluginCartao.Mundo.PLAY)
        mundo(CruzLogica.Categoria.JOGAR, R.string.cruz_jogar, IconeCruz.Tipo.JOGAR, comContinuar(CruzLogica.Categoria.JOGAR, jogos))
    }
} }

/** Aplicativos: os mais usados, as pastas mostradas e "Todos os apps". */
internal fun MontagemCruz.aplicativosNaCruz() { with(a) {
    // Aplicativos: os 8 mais usados dos que moram aqui (nem movidos nem automáticos de Assistir/Ouvir) e "Todos os apps".
    // A coluna mostra os APPS_NA_COLUNA primeiros já na ordem escolhida para o mundo (A–Z corta pelo alfabeto, não pelo uso).
    val idsApps = porDestino[CruzLogica.Categoria.APLICATIVOS].orEmpty()
    val apps = (arrumar(CruzLogica.Categoria.APLICATIVOS, CruzLogica.ordenarApps(idsApps, ultimoUso, frequencia, fixados),
            idsApps.associateWith { nomeApp(it, porPacote.getValue(it).nome) }, fixados)
            .take(CruzLogica.APPS_NA_COLUNA) + CruzLogica.ID_TODOS_APPS).map { id ->
        if (id == CruzLogica.ID_TODOS_APPS) HomeCruz.Item(id, getString(R.string.cruz_todos_apps),
            CruzLogica.linhas(getString(R.string.cruz_todos_apps_sub), contaApps()),
            icCruz(id, IconeCruz.Tipo.TODOS_APPS), { abrirTodos() })
        else porPacote.getValue(id).let { app ->
            val nome = nomeApp(id, app.nome)
            HomeCruz.Item("app:$id", nome, linhasApp(id, nome), icApp(app), { abrir(id) }, opcoes = { menuAppCruz(id) },
                progresso = progressoDoApp(id))
        }
    }
    // Pastas mostradas na tela inicial (AppFolders, 22/11/2026): entram antes de "Todos os apps" e abrem a tela já nelas.
    val pastasNaCruz = AppFolders.Rules.pinned(AppFolders.all(this), CruzLogica.Categoria.APLICATIVOS.id).map { f ->
        HomeCruz.Item("pasta:${f.id}", f.name, getString(R.string.cruz_apps_n, f.apps.count { it in porPacote }),
            icCruz("pasta:${f.id}", IconeCruz.Tipo.TODOS_APPS), { abrirTodosNaPasta(f.id) }, opcoes = { menuPasta(f.id) })
    }
    val extrasApps = pastasNaCruz + itensDePlugin(PluginCartao.Mundo.APPS)
    val appsComPastas = if (extrasApps.isEmpty()) apps else apps.dropLast(1) + extrasApps + apps.last()
    mundo(CruzLogica.Categoria.APLICATIVOS, R.string.cruz_aplicativos, IconeCruz.Tipo.APLICATIVOS, comContinuar(CruzLogica.Categoria.APLICATIVOS, appsComPastas))
} }
