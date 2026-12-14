package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.HomeConstants
import br.paulo.tvlauncher.resources.R
import android.content.Intent
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.games.TurmaDiscordTv
import br.paulo.tvlauncher.home.AppShelf
import br.paulo.tvlauncher.home.CategoriaApps
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.home.CustomIcons
import br.paulo.tvlauncher.home.HomeAppLoader.Item
import br.paulo.tvlauncher.home.MidiaRecente
import br.paulo.tvlauncher.home.Organizacao
import br.paulo.tvlauncher.home.PacoteIcones
import br.paulo.tvlauncher.home.abrir
import br.paulo.tvlauncher.home.atualizarCruz
import br.paulo.tvlauncher.home.prateleirasManuais
import br.paulo.tvlauncher.home.prefsApps
import br.paulo.tvlauncher.listen.Podcasts
import br.paulo.tvlauncher.listen.Radios
import br.paulo.tvlauncher.player.BarraTempo
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.Posicao
import br.paulo.tvlauncher.settings.Planos
import java.util.Locale
import br.paulo.tvlauncher.home.recriar

/*
 * O que a barra da HOME mostra e faz em cada item (continuar, jogos, mídia, pendrive, podcast, rádio, mover e trocar
 * ícone), que saiu da MainActivity (Refatoração G, frente A, 02/12/2026). As views e o estado continuam na activity.
 */

/**
 * Lê, na fila dos apps, o que o Continuar da cruz mostra além de TV/série/filme (HomeContinue, HOME passo 5).
 * [cartoes] = false deixa os cartões dos apps como estão (a 1ª entrega à cruz não espera o provedor de TV; ver
 * preencherContinuar).
 */
internal fun MainActivity.lerContinuarCruz(cartoes: Boolean = true) {
    val l = br.paulo.tvlauncher.home.HomeContinue.load(this, HomeConstants.MIDIA_NO_CONTINUAR, readCards = cartoes)
    if (cartoes) deFora.apps = l.appCards
    continuarCruz.radio = l.radio
    continuarCruz.midiaPorApp = l.mediaByApp
    continuarCruz.assinados = l.followedPodcasts
    continuarCruz.podcast = l.podcast
    continuarCruz.midia = l.media
}

/** Os jogos visíveis na TV (instalados por você ou sempre mostrados), sem os ocultos e os da visita. */
internal fun MainActivity.jogosNaCruz(): List<Item> {
    val ocultos = Organizacao.ocultos(this)
    val daVisita = if (ModoVisita.ativo(this)) ModoVisita.apps(this) else emptySet()
    return instalados.filter { JogosTv.ehJogo(this, it.pacote) && it.pacote !in ocultos && it.pacote !in daVisita }
}

/** Até [JOGOS_NO_CONTINUAR] jogos já abertos, do mais recente. */
internal fun MainActivity.jogosRecentes(): List<Pair<String, Item>> =
    jogosNaCruz().filter { (ultimoUso[it.pacote] ?: 0L) > 0L }.sortedByDescending { ultimoUso[it.pacote] }
        .take(HomeConstants.JOGOS_NO_CONTINUAR).map { it.pacote to it }

/** "há 2 horas", "ontem"… no idioma da TV; null sem data ou no futuro. */
internal fun MainActivity.quando(ms: Long?): String? {
    val agora = System.currentTimeMillis()
    if (ms == null || ms <= 0L || ms > agora + 60_000) return null
    // Menos de 1 min: "agora" (o Android diria "Há 0 minuto"). Senão "há 5 min", abreviado e com minúscula,
    // porque entra no meio da frase ("Aberto há 5 min").
    if (ClockAge.of(ms, agora) < 60_000) return getString(R.string.pg_agora)
    return android.text.format.DateUtils.getRelativeTimeSpanString(ms, agora, android.text.format.DateUtils.MINUTE_IN_MILLIS,
        android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE).toString().replaceFirstChar { it.lowercase(Locale.getDefault()) }
}

/** Ano · duração (filme) · nota, numa linha. */
internal fun MainActivity.metaFicha(f: PlayerArmazem.FichaHome, serie: Boolean): String? = CruzLogica.juntar(
    f.ano?.takeIf { it > 1800 }?.toString(),
    if (serie) null else f.duracaoMin?.takeIf { it > 0 }?.let { duracaoTexto(it) },
    f.nota?.takeIf { it > 0f }?.let { "★ " + String.format(Locale.getDefault(), "%.1f", it) })

/** Quanto falta do episódio parado no meio. */
internal fun MainActivity.faltaSerie(f: PlayerArmazem.FichaHome): String? = capasDaHome.posicoes[f.chave]?.takeIf { it.duracao > 0 && it.ms > 0 && it.ms < it.duracao }
    ?.let { BarraTempo.faltam(this, BarraTempo.duracao(it.duracao - it.ms)) }   // arredonda como a ficha (teste 100%, 23/11/2026: 1 h 35 × 1 h 36)

internal fun MainActivity.faltaMidia(r: MidiaRecente.Registro): String? = r.takeIf { it.durMs > 0 && it.posMs in 1 until it.durMs }
    ?.takeIf { it.durMs > it.posMs }?.let { BarraTempo.faltam(this, BarraTempo.duracao(it.durMs - it.posMs)) }

/** Um app na cruz: a frase dele, o que você viu/ouviu por último nele (sessão de mídia) e quando abriu. */
internal fun MainActivity.linhasApp(pacote: String, nome: String): String = CruzLogica.linhas(subApp(pacote, nome),
    continuarCruz.midiaPorApp[pacote]?.let { r -> getString(R.string.cruz_por_ultimo, CruzLogica.juntar(r.titulo, r.sub) ?: r.titulo) },
    quando(ultimoUso[pacote])?.let { getString(R.string.cruz_aberto, it) })

/** Central de jogos: a turma do Discord e os controles ligados, cada um na sua linha. */
internal fun MainActivity.linhasCentral(): String {
    val controles = runCatching { JogosTv.controles().size }.getOrDefault(0)
    return CruzLogica.linhas(resumoSofa(), controles.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.jogos_controles, it, it) },
        jogosRecentes().firstOrNull()?.let { (p, it) -> CruzLogica.juntar(getString(R.string.cruz_por_ultimo, it.nome), quando(ultimoUso[p])) })
}

/** Pendrives/HDs ligados agora (nome do volume). */
private fun lerPendrives(ctx: android.content.Context): List<String> = runCatching {
    (ctx.getSystemService(android.content.Context.STORAGE_SERVICE) as android.os.storage.StorageManager).storageVolumes
        .filter { it.isRemovable && it.state == android.os.Environment.MEDIA_MOUNTED }.map { it.getDescription(ctx) }
}.getOrDefault(emptyList()).take(2)

/** Última lista de pendrives, para todas as HOMEs do processo (nome Home*: fica no curinga do baseline-prof). */
private object HomePendrivesCache {
    @Volatile var lista: List<String>? = null
    @Volatile var lidoEm = 0L
    val lendo = java.util.concurrent.atomic.AtomicBoolean(false)
    const val VALIDADE_MS = 5_000L
}

/** Pendrives/HDs ligados (nome do volume). getVolumeList ia ao sistema na thread da tela a cada volta à HOME (atrace da
 *  Sala, 09/12/2026): agora só a primeira leitura é na hora; depois vale a última lista, e uma releitura no fundo
 *  (passados 5 s) redesenha a cruz se um pendrive entrou ou saiu. */
internal fun MainActivity.pendrivesCruz(): List<String> {
    val c = HomePendrivesCache
    val agora = android.os.SystemClock.elapsedRealtime()
    val lista = c.lista ?: lerPendrives(this).also { c.lista = it; c.lidoEm = agora }
    if (ClockAge.elapsed(c.lidoEm, agora) > HomePendrivesCache.VALIDADE_MS && c.lendo.compareAndSet(false, true)) {
        val app = applicationContext
        Fundo.rodar("home-pendrives") {
            try {
                val nova = lerPendrives(app)
                c.lidoEm = android.os.SystemClock.elapsedRealtime()
                if (nova != c.lista) { c.lista = nova; ui.post { if (!isDestroyed) atualizarCruz() } }
            } finally { c.lendo.set(false) }
        }
    }
    return lista
}

internal fun MainActivity.faltaPodcast(p: Podcasts.Posicao): String =
    if (p.durMs > p.ms) BarraTempo.faltam(this, BarraTempo.duracao(p.durMs - p.ms)) else ""

internal fun MainActivity.tocarRadioCruz(r: Radios.Radio) {
    if (semRede.semInternetCruz) { cruz?.naoAbriu(); return }
    OuvirServico.tocarRadio(this, r)   // toca e fica na HOME; a pílula "Tocando agora" aparece
}

/** Retoma o episódio de onde parou (o feed já está no cache); sem o feed, abre a tela de Podcasts. */
internal fun MainActivity.retomarPodcastCruz(p: Podcasts.Posicao) {
    Fundo.rodar("podcast-continuar") {
        val ass = runCatching { Podcasts.assinaturas(this).firstOrNull { it.url == p.feed } }.getOrNull()
        val feed = runCatching { Podcasts.feeds(this)[p.feed] }.getOrNull()
        val ep = Podcasts.episodioDe(feed?.episodios, p.guid)
        ui.post {
            if (isDestroyed) return@post
            if (ep != null && feed != null) OuvirServico.tocarEpisodio(this, OuvirServico.EpisodioTocando(p.feed,
                p.podcast.ifEmpty { ass?.titulo ?: feed.titulo }, feed.capa, ep), OuvirServico.RETOMAR)
            else try { startActivity(Intent(this, PodcastsActivity::class.java)) } catch (e: Exception) { cruz?.naoAbriu() }
        }
    }
}

/**
 * App de mídia do Continuar: com a sessão ainda aberta, música volta a tocar sem sair da HOME e vídeo abre o player
 * do app (a "atividade da sessão"); sem sessão, abre o app (a maioria retoma sozinho de onde parou).
 */
internal fun MainActivity.abrirMidiaCruz(pacote: String) {
    val sessao = runCatching {
        getSystemService(android.media.session.MediaSessionManager::class.java)
            ?.getActiveSessions(android.content.ComponentName(this, OuvinteNotificacoes::class.java))
            ?.firstOrNull { it.packageName == pacote }
    }.getOrNull()
    val musica = CategoriaApps.destino(pacote, categoria(pacote), false, CategoriaApps.escolhas(this)[pacote], catsFicha?.get(pacote)) == CruzLogica.Categoria.OUVIR
    if (sessao != null && musica) { runCatching { sessao.transportControls.play() }.onSuccess { return } }
    val pi = sessao?.sessionActivity
    if (pi != null) {
        val ok = runCatching {
            val op = android.app.ActivityOptions.makeBasic()
            if (android.os.Build.VERSION.SDK_INT >= 34)
                op.setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            pi.send(this, 0, null, null, null, null, op.toBundle())
        }.isSuccess
        if (ok) return
    }
    abrir(pacote)
}

internal fun MainActivity.menuMidiaCruz(pacote: String, nomeApp: String) {
    val opcoes = listOf(
        MainActivity.Opcao(getString(R.string.cruz_abrir_app, nomeApp)) { abrir(pacote) },
        MainActivity.Opcao(getString(R.string.cruz_tirar_continuar)) {
            Fundo.rodar("midia-esquecer") { MidiaRecente.esquecer(this, pacote); lerContinuarCruz(); ui.post { if (!isDestroyed) atualizarCruz() } }
        })
    menuAberto = Estilo.lista(this, nomeApp, opcoes.map { it.rotulo }) { i -> opcoes[i].acao() }
}

/**
 * "Trocar ícone" (18/11/2026): escolhe o pacote (se houver mais de um) e abre a grade dele para este app; "Ícone
 * original" volta ao do app. Pacote de ícones de outro desenvolvedor é do plano Pro.
 */
internal fun MainActivity.trocarIconeCruz(pacote: String) {
    if (!Planos.permite(this, Planos.Recurso.PLUGINS)) { startActivity(Intent(this, ConhecerProActivity::class.java)); return }
    val pacotes = PacoteIcones.deFora(this)
    val temTroca = CustomIcons.escolha(this, pacote) != null
    if (pacotes.isEmpty() && !temTroca) { AvisoTv.rapido(this, getString(R.string.wp_trocar_icone), getString(R.string.wp_icone_sem_pacote)); return }
    val classe = packageManager.getLeanbackLaunchIntentForPackage(pacote)?.component?.className
    fun abrir(p: String) = startActivity(Intent(this, IconPickerActivity::class.java)
        .putExtra(IconPickerActivity.EXTRA_APP, pacote).putExtra(IconPickerActivity.EXTRA_CLASSE, classe)
        .putExtra(IconPickerActivity.EXTRA_PACOTE, p).putExtra(IconPickerActivity.EXTRA_NOME, nomeDe(pacote)))
    if (pacotes.size == 1 && !temTroca) { abrir(pacotes[0].first); return }
    val nomes = pacotes.map { it.second } + getString(R.string.wp_icone_voltar)
    menuAberto = Estilo.lista(this, getString(R.string.wp_icone_titulo, nomeDe(pacote)), nomes) { i ->
        if (i < pacotes.size) abrir(pacotes[i].first)
        else { CustomIcons.definir(this, pacote, null); recriar("icone_app") }   // volta a seguir o pacote de todos (ou o do app)
    }
}

/** "Mover para…": Assistir, Ouvir, Jogar (com a Central ligada) ou Aplicativos; a atual vem marcada. */
internal fun MainActivity.moverAppCruz(pacote: String) {
    val eraJogo = JogosTv.ehJogo(this, pacote)
    val atual = CategoriaApps.destino(pacote, categoria(pacote), eraJogo && JogosTv.cardLigado(this), CategoriaApps.escolhas(this)[pacote], catsFicha?.get(pacote))
    val destinos = CategoriaApps.DESTINOS.filter { it != CruzLogica.Categoria.JOGAR || JogosTv.cardLigado(this) }
    val nomes = destinos.map { k -> getString(when (k) {
        CruzLogica.Categoria.ASSISTIR -> R.string.cruz_assistir
        CruzLogica.Categoria.OUVIR -> R.string.cruz_ouvir
        CruzLogica.Categoria.JOGAR -> R.string.cruz_jogar
        else -> R.string.cruz_aplicativos
    }) + if (k == atual) getString(R.string.pp_ativo) else "" }
    menuAberto = Estilo.lista(this, getString(R.string.cruz_mover_titulo, nomeDe(pacote)), nomes) { i ->
        val k = destinos[i]
        if (k == atual) return@lista
        CategoriaApps.escolher(this, pacote, k, categoria(pacote), eraJogo, catsFicha?.get(pacote))
        // A prateleira escolhida à mão em Todos os apps que fica em outro mundo deixa de valer: o mundo novo manda.
        val prat = prateleirasManuais().toMutableMap()
        if (AppShelf.Shelf.of(prat[pacote])?.let { it.world != k } == true) { prat.remove(pacote); prefsApps().edit().putString("shelves", AppShelf.toJson(prat)).apply() }
        getSharedPreferences(HomeConstants.PREFS_CRUZ, android.content.Context.MODE_PRIVATE).edit().putString(k.id, "app:$pacote").apply()   // a coluna nova abre nele
        atualizarAposMudanca(null)
    }
}

/** Linha de baixo do item "Sofá": a turma do Discord (última vista na tela Jogos) ou os controles ligados. */
internal fun MainActivity.resumoSofa(): String {
    val t = (TurmaDiscordTv.guardado(this) as? TurmaDiscordTv.Estado.Pronta)?.turma
    if (t != null) {
        val sala = t.salas.firstOrNull()
        return if (sala != null) getString(R.string.cruz_sofa_voz, sala.membros.size, sala.nome)
            else listOf(t.servidor, getString(R.string.turma_online, t.online)).filter { it.isNotEmpty() }.joinToString(" · ")
    }
    val controles = runCatching { JogosTv.controles().size }.getOrDefault(0)
    return if (controles > 0) resources.getQuantityString(R.plurals.jogos_controles, controles, controles) else getString(R.string.cruz_sofa_sub)
}
