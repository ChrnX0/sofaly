package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.nomeDe
import br.paulo.tvlauncher.jogosRecentes
import br.paulo.tvlauncher.quando
import br.paulo.tvlauncher.metaFicha
import br.paulo.tvlauncher.faltaSerie
import br.paulo.tvlauncher.faltaMidia
import br.paulo.tvlauncher.linhasApp
import br.paulo.tvlauncher.faltaPodcast
import br.paulo.tvlauncher.tocarRadioCruz
import br.paulo.tvlauncher.retomarPodcastCruz
import br.paulo.tvlauncher.abrirMidiaCruz
import br.paulo.tvlauncher.menuMidiaCruz
import br.paulo.tvlauncher.FilmesActivity
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.HomeAppLoader.Item
import br.paulo.tvlauncher.home.PluginsTv
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.SeriesActivity
import br.paulo.tvlauncher.listen.Podcasts
import br.paulo.tvlauncher.player.BarraTempo
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.Vod
import br.paulo.tvlauncher.screensaver.PluginCartao
import br.paulo.tvlauncher.epLegivel
import br.paulo.tvlauncher.abrirCatalogo
import br.paulo.tvlauncher.abrirTv
import br.paulo.tvlauncher.icApp
import br.paulo.tvlauncher.icCruz

/**
 * A montagem da cruz da HOME: [atualizarCruz] refaz os mundos com os dados de agora e [itensDePlugin] traz os cartões
 * de plugin de cada mundo. Saíram de HomeMotion.kt em 08/12/2026 sem mudar nada; o movimento e a arte do item ficam lá.
 * 14/12/2026 (refatoração G): o que todos os mundos usam virou a [MontagemCruz] e cada mundo (Assistir, Ouvir, Jogar,
 * Aplicativos) mora em HomeCrossWorlds.kt. Mesmo código e mesma ordem de antes, só repartido.
 */

/** Refaz a lista da cruz com os dados de agora. Barato: a HomeCruz só recria views quando os ids mudam. */
internal fun MainActivity.atualizarCruz() {
    val c = cruz ?: return
    if (!continuarCruz.lido) return
    val m = MontagemCruz(this)   // o programa no ar, os apps de cada mundo e o Continuar, na ordem de antes
    val cats = m.cats
    m.mundo(CruzLogica.Categoria.FERRAMENTAS, R.string.cruz_ferramentas, IconeCruz.Tipo.FERRAMENTAS, ferramentasDaCruz())
    deFora.capas.atualizar {
        m.assistirNaCruz()
        m.ouvirNaCruz()
        m.jogarNaCruz()
        m.aplicativosNaCruz()
    }

    c.definir(comMenuDoSofaly(cats))
    c.itemAtual()?.let { vitrineDoItem(it) }   // os cartões chegam depois do 1º desenho: a vitrine se acerta
    if (focoInicialNaTv && !todosAbertos) { focoInicialNaTv = false; c.requestFocus() }
    else if (currentFocus == null && !todosAbertos) c.requestFocus()
}

/**
 * O que os mundos da cruz dividem numa [atualizarCruz]: a hora, o programa no ar, a situação de cada item, os apps de
 * cada mundo e o Continuar ([doMundo]). As funções rodam com a HOME ([a]) como receptor, então o código é o mesmo de
 * quando tudo era uma função só; [mundo] é a antiga função local categoria (põe o mundo em [cats] se tiver itens).
 */
internal class MontagemCruz(val a: MainActivity) {
    val agora = System.currentTimeMillis()
    val programa = a.continuarCruz.ultimoTv?.programas?.firstOrNull { it.inicio <= agora && agora < it.fim && it.titulo.isNotBlank() }
    fun faltaFilme(f: PlayerArmazem.FichaHome): String? = with(a) { capasDaHome.posicoes[f.chave]?.takeIf { it.duracao > 0 && Vod.deveRetomar(it) }
        ?.let { BarraTempo.faltam(this, BarraTempo.duracao(it.duracao - it.ms)) } }   // arredonda como a ficha (teste 100%, 23/11/2026: 1 h 35 × 1 h 36)
    // Quanto já foi visto (barra no pé do ícone em Continuar): filme/série pela posição salva; TV, o programa no ar.
    fun visto(f: PlayerArmazem.FichaHome, serie: Boolean): Float? = with(a) { capasDaHome.posicoes[f.chave]
        ?.takeIf { serie || Vod.deveRetomar(it) }?.let { ProgressRules.fraction(it.ms, it.duracao) } }
    // Bloco de guia com mais de 6 h (o canal sem grade põe um título só para o dia todo; Sala, 25/11/2026: "Ding-Ding Pula ·
    // 42% · faltam 14 h 2 min"): mostra o título, sem % nem quanto falta, que ali não querem dizer nada.
    val blocoLongo = programa != null && programa.fim - programa.inicio > CruzLogica.PROGRAMA_LONGO_MS
    val noAr = programa?.takeIf { it.fim > it.inicio && !blocoLongo }?.let { ProgressRules.fraction(agora - it.inicio, it.fim - it.inicio) }
    // Sem internet: Séries, Filmes, Rádio e Podcasts avisam antes do OK (Na rede, TV gravada e pendrive seguem normais).
    val precisa = if (a.semRede.semInternetCruz) a.getString(R.string.cruz_precisa_internet) else null
    // A situação de cada item (1ª linha do canto de baixo à direita), sempre "rótulo + o quê · % · quanto falta" (Paulo, 18/11/2026 14:15
    // local: "mais inteligente, coerente e lógico"). Gravando vence No ar; Tocando vence Parou em.
    fun situacaoTv(oQue: String?, tira: String?): CruzLogica.Situacao? = with(a) {
        extrasCruz.gravando?.let { CruzLogica.Situacao(getString(R.string.cruz_canto_gravando), it, "tv") }
            ?: programa?.let { p -> CruzLogica.Situacao(getString(R.string.cruz_canto_no_ar),
                CruzLogica.andamento(oQue, noAr, if (blocoLongo) null else linhaAgoraTv(p, agora, comPrograma = false)), "tv", listOfNotNull(tira)) }
                ?.takeIf { it.texto.isNotEmpty() } }
    fun situacaoParou(oQue: String?, fracao: Float?, falta: String?, tira: String?, origem: String): CruzLogica.Situacao? = with(a) {
        falta?.takeIf { it.isNotBlank() }?.let { CruzLogica.Situacao(getString(R.string.cruz_canto_parou), CruzLogica.andamento(oQue, fracao, it), origem, listOfNotNull(tira)) } }
    fun situacaoTocando(tipo: String): CruzLogica.Situacao? = with(a) { tocando.ouvindoCruz?.takeIf { it.first == tipo && it.second.isNotBlank() }
        ?.let { CruzLogica.Situacao(getString(R.string.cruz_canto_tocando), it.second, tipo, listOf(getString(R.string.cruz_tocando, it.second))) } }
    fun fracaoPodcast(p: Podcasts.Posicao): Float? = ProgressRules.fraction(p.ms, p.durMs)
    val cats = ArrayList<HomeCruz.Categoria>()
    // Opções de cada mundo (WorldOptions, 22/11/2026): nome trocado e mundo escondido; a ordem entra em appsDe/jogos/apps.
    fun mundo(k: CruzLogica.Categoria, nome: Int, tipo: IconeCruz.Tipo, itens: List<HomeCruz.Item>) { with(a) {
        val o = WorldOptions.of(this, k)
        if (itens.isNotEmpty() && WorldOptions.Rules.visible(k, o))
            cats += HomeCruz.Categoria(k, o.name ?: getString(nome), icCruz("cat:" + k.id, tipo), itens, soIcone = o.iconOnly)
    } }
    // Arruma os ids de um mundo pela ordem que a pessoa escolheu (uso = como sempre; A–Z; à mão).
    fun arrumar(k: CruzLogica.Categoria, ids: List<String>, nomes: Map<String, String>, fixos: Collection<String>): List<String> = with(a) {
        val o = WorldOptions.of(this, k)
        // Aleatória: a mesma ordem o dia todo (semente = o dia), senão o foco pularia a cada redesenho da HOME
        WorldOptions.Rules.arrange(ids, o.sort, nomes, o.manual, fixos, ultimoUso, System.currentTimeMillis() / 86_400_000L)
    }
    fun nomeApp(id: String, original: String) = AppNames.name(a, id, original)

    // Os apps visíveis (appsVisiveis), cada um na categoria dele (CategoriaApps: escolha manual "Mover para…" > tipo
    // que o app declara > Aplicativos). Os jogos moram em Jogar (jogosNaCruz).
    val porPacote = LinkedHashMap<String, Item>()
    init { for (item in a.visiveis) porPacote[item.pacote] = item }
    val escolhasCat = CategoriaApps.escolhas(a)
    val porDestino = porPacote.keys.groupBy { CategoriaApps.destino(it, a.categoria(it), false, escolhasCat[it], a.catsFicha?.get(it)) }
    val frequencia = a.frequenciaApps()
    val fixados = a.fixadosCruz()
    // Barra de progresso real nos apps (Paulo, 30/11/2026: "todos os outros apps também"): onde o app parou, pela sessão
    // de mídia que ele publica (MidiaRecente: YouTube, Netflix, Spotify...). App que não diz a posição fica sem barra.
    fun progressoDoApp(pacote: String): Float? = a.continuarCruz.midia.firstOrNull { it.registro.pacote == pacote }?.let { MidiaRecente.progresso(it.registro) }
    fun appsDe(k: CruzLogica.Categoria): List<HomeCruz.Item> = with(a) {
        arrumar(k, CruzLogica.ordenarApps(porDestino[k].orEmpty(), ultimoUso, frequencia, fixados),
            porDestino[k].orEmpty().associateWith { nomeApp(it, porPacote.getValue(it).nome) }, fixados).map { id -> porPacote.getValue(id).let { app ->
            val nome = nomeApp(id, app.nome)
            HomeCruz.Item("app:$id", nome, linhasApp(id, nome), icApp(app), { abrir(id) }, opcoes = { menuAppCruz(id) },
                progresso = progressoDoApp(id))
        } } }

    // Continuar (18/11/2026, pedido do dono): o canal de TV primeiro (a TV da casa); depois, do mais recente para o mais
    // antigo, a série, o filme, a última rádio, o podcast pela metade, até 3 jogos e o último de cada app de mídia
    // (YouTube, Spotify, Netflix…; MidiaRecente). "Dormir em 30 min" no fim, à noite.
    // O nome de cada item é O QUE ele é (TV, Série, Filme, Rádio, Podcast, Jogo, ou o app), como nas outras categorias;
    // o título vem embaixo e o resto no canto (Paulo, 19/11/2026 12:30 local: "tem q mostrar o nome do que é… eu gosto
    // de coerência"). Antes o nome era o título, cortado ("Lei e Ordem: Unid…") e sem dizer o que era.
    // 21/11/2026 (Paulo): o Continuar deixou de ser um mundo. Cada mundo ganha um item "Continuar" no topo com a última
    // coisa dele (itemContinuar): TV, série, filme e apps de vídeo em Assistir; rádio, podcast e apps de música em Ouvir;
    // o último jogo em Jogar; o último app em Aplicativos. Os itens abaixo são os mesmos de antes, só vão para o mundo certo.
    val doMundo = HashMap<CruzLogica.Categoria, ArrayList<Pair<Long, HomeCruz.Item>>>()
    fun guardar(k: CruzLogica.Categoria, quando: Long, item: HomeCruz.Item) { doMundo.getOrPut(k) { ArrayList() } += quando to item }
    init { with(a) {
        continuarCruz.ultimoTv?.let { u ->
            guardar(CruzLogica.Categoria.ASSISTIR, continuarCruz.ultimoTvEm, HomeCruz.Item("c:tv", getString(R.string.home_card_tv),
                CruzLogica.linhas(programa?.titulo, linhasTvCruz(u, programa, agora, comPrograma = false)), icCruz("c:tv", IconeCruz.Tipo.TV), { abrirTv() }, progresso = noAr,
                situacao = situacaoTv(null, linhaAgoraTv(programa, agora, comPrograma = false))))
        }
        val recentes = ArrayList<Pair<Long, HomeCruz.Item>>()
        if (continuarCruz.temVod) {
            capasDaHome.fichaSerie?.let { f -> recentes += (capasDaHome.posicoes[f.chave]?.quando ?: 0L) to HomeCruz.Item("c:serie", getString(R.string.continue_series),
                CruzLogica.linhas(CruzLogica.semMarca(f.titulo), CruzLogica.juntar(epLegivel(f.episodio), faltaSerie(f)), metaFicha(f, serie = true)),
                icCruz("c:serie", IconeCruz.Tipo.SERIES), { abrirCatalogo(SeriesActivity::class.java) }, progresso = visto(f, serie = true),
                situacao = situacaoParou(epLegivel(f.episodio), visto(f, serie = true), faltaSerie(f),
                    CruzLogica.juntar(epLegivel(f.episodio), faltaSerie(f)), "c:serie")) }
            capasDaHome.fichaFilme?.let { f -> recentes += (capasDaHome.posicoes[f.chave]?.quando ?: 0L) to HomeCruz.Item("c:filme", getString(R.string.cruz_filme),
                CruzLogica.linhas(CruzLogica.semMarca(f.titulo), faltaFilme(f), metaFicha(f, serie = false)),
                icCruz("c:filme", IconeCruz.Tipo.FILMES), { abrirCatalogo(FilmesActivity::class.java) }, progresso = visto(f, serie = false),
                situacao = situacaoParou(null, visto(f, serie = false), faltaFilme(f), faltaFilme(f), "c:filme")) }
        }
        continuarCruz.radio?.let { (r, ouvidaEm) -> recentes += ouvidaEm to HomeCruz.Item("c:radio", getString(R.string.cruz_radio),
            CruzLogica.linhas(r.nome, quando(ouvidaEm)?.let { getString(R.string.cruz_tocou, it) }),
            icCruz("c:radio", IconeCruz.Tipo.RADIO), { tocarRadioCruz(r) }, situacao = situacaoTocando("radio")?.takeIf { it.texto.contains(r.nome, true) }) }
        continuarCruz.podcast?.let { p -> recentes += p.em to HomeCruz.Item("c:podcast", getString(R.string.continue_podcast),
            CruzLogica.linhas(p.titulo, p.podcast, faltaPodcast(p), quando(p.em)?.let { getString(R.string.cruz_tocou, it) }),
            icCruz("c:podcast", IconeCruz.Tipo.PODCASTS), { retomarPodcastCruz(p) },
            progresso = fracaoPodcast(p),
            situacao = situacaoTocando("podcast") ?: situacaoParou(null, fracaoPodcast(p), faltaPodcast(p), faltaPodcast(p), "c:podcast")) }
        for ((pacote, item) in jogosRecentes()) recentes += (ultimoUso[pacote] ?: 0L) to HomeCruz.Item("c:jogo:$pacote", getString(R.string.cruz_jogo),
            CruzLogica.linhas(item.nome, quando(ultimoUso[pacote])?.let { getString(R.string.cruz_jogado, it) }), icApp(item), { abrir(pacote) }, opcoes = { menuAppCruz(pacote) })
        for (m in continuarCruz.midia) {
            val nomeApp = nomeDe(m.registro.pacote)
            recentes += m.registro.quando to HomeCruz.Item("c:midia:${m.registro.pacote}", nomeApp,
                CruzLogica.linhas(m.registro.titulo, m.registro.sub, faltaMidia(m.registro), quando(m.registro.quando)?.let { getString(R.string.cruz_aberto, it) }),
                m.capa ?: instalados.firstOrNull { it.pacote == m.registro.pacote }?.let { icApp(it) } ?: icCruz("c:midia", IconeCruz.Tipo.CONTINUAR),
                { abrirMidiaCruz(m.registro.pacote) }, progresso = MidiaRecente.progresso(m.registro),
                opcoes = { menuMidiaCruz(m.registro.pacote, nomeApp) },
                situacao = situacaoParou(null, MidiaRecente.progresso(m.registro), faltaMidia(m.registro), faltaMidia(m.registro), "c:midia"))
        }
        for ((quando, item) in recentes) {
            val id = item.id
            val k = when {
                id == "c:serie" || id == "c:filme" -> CruzLogica.Categoria.ASSISTIR
                id == "c:radio" || id == "c:podcast" -> CruzLogica.Categoria.OUVIR
                id.startsWith("c:jogo:") -> CruzLogica.Categoria.JOGAR
                id.startsWith("c:midia:") -> id.removePrefix("c:midia:").let { p ->
                    if (CategoriaApps.destino(p, a.categoria(p), false, escolhasCat[p], catsFicha?.get(p)) == CruzLogica.Categoria.OUVIR)
                        CruzLogica.Categoria.OUVIR else CruzLogica.Categoria.ASSISTIR }
                else -> CruzLogica.Categoria.ASSISTIR
            }
            guardar(k, quando, item)
        }
        // Aplicativos: os apps que moram lá, pelo último uso.
        for (id in porDestino[CruzLogica.Categoria.APLICATIVOS].orEmpty()) {
            val em = ultimoUso[id]?.takeIf { it > 0L } ?: continue
            val app = porPacote.getValue(id)
            guardar(CruzLogica.Categoria.APLICATIVOS, em, HomeCruz.Item("app:$id", app.nome,
                CruzLogica.linhas(app.nome, quando(em)?.let { getString(R.string.cruz_aberto, it) }), icApp(app), { abrir(id) }, opcoes = { menuAppCruz(id) }))
        }
    } }
    // Proposta A dos cartões dos apps (AppChannels.Mode.COLUMN): até 6 cartões no fim da coluna do mundo do app,
    // um de cada app por vez; só de apps visíveis.
    // Barra única (24/11/2026): os cards de conteúdo (capas de filmes e episódios) entram sempre no fim do mundo do app,
    // como as fileiras do Projectivy; ◀ ▶ chegam neles e OK abre direto o título.
    fun cartoesColuna(k: CruzLogica.Categoria): List<HomeCruz.Item> = with(a) {
        AppChannels.intercalar(deFora.apps.filter { cd -> cd.pacote in porPacote &&
            CategoriaApps.destino(cd.pacote, a.categoria(cd.pacote), false, escolhasCat[cd.pacote], catsFicha?.get(cd.pacote)) == k },
            AppChannels.MAX_NA_BARRA).map { cd ->
            HomeCruz.Item("card:${cd.id}", nomeDe(cd.pacote), CruzLogica.linhas(cd.titulo, cd.detalhe.takeIf { it.isNotBlank() }, cd.canal.takeIf { it.isNotBlank() }),
                deFora.capas.de(this, cd, porPacote[cd.pacote]?.let { icApp(it) }),
                { if (!AppChannels.abrir(this, cd)) cruz?.naoAbriu() }, opcoes = { menuAppCruz(cd.pacote) })
        } }
    // Continuar é opção (Paulo, 22/11/2026: os apps já guardam onde pararam, o item repetia a função). Desligado de
    // fábrica; ligado, só retoma o que guarda a posição: TV, séries, filmes, rádio e podcast nossos e os apps que avisam
    // pela sessão de mídia onde pararam (c:midia). Jogo e app só "aberto por último" ficam de fora.
    val mostrarContinuar = ContinueOption.on(a)
    fun comContinuar(k: CruzLogica.Categoria, itens: List<HomeCruz.Item>): List<HomeCruz.Item> = with(a) {
        (itens + cartoesColuna(k)).let { l -> if (!mostrarContinuar) l else
            itemContinuar(k, doMundo[k].orEmpty().filter { ContinueOption.keeps(it.second.id) })?.let { listOf(it) + l } ?: l } }
}

/**
 * Cartões de plugin ([PluginCartao]) do mundo [m] (v2, 24/11/2026: o plugin escolhe o mundo; v1 = Assistir). Com
 * imagem do próprio plugin, ela vira o ícone; sem, o ícone de plugin da Sofaly. Quem desenha é a HOME.
 */
internal fun MainActivity.itensDePlugin(m: PluginCartao.Mundo): List<HomeCruz.Item> =
    deFora.plugins.withIndex().filter { it.value.mundo == m }.map { (i, p) ->
        val id = "plugin:${p.pacote}:$i"
        HomeCruz.Item(id, p.titulo.ifEmpty { p.valor },
            if (p.titulo.isEmpty()) p.detalhe else listOf(p.valor, p.detalhe).filter { it.isNotEmpty() }.joinToString(" · "),
            p.imagem?.let { deFora.imagensPlugin[p.pacote + "|" + it] } ?: icCruz(id, IconeCruz.Tipo.PLUGIN), { PluginsTv.abrir(this, p) })
    }
