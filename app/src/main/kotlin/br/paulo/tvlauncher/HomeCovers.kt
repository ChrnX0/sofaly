package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.home.FrasesApps
import br.paulo.tvlauncher.home.HomeAppArt
import br.paulo.tvlauncher.home.IconeApp
import br.paulo.tvlauncher.home.abrir
import br.paulo.tvlauncher.home.atualizarCruz
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.PlayerFiltro
import br.paulo.tvlauncher.player.PlayerLogos
import br.paulo.tvlauncher.player.Gravacoes
import br.paulo.tvlauncher.home.PluginsTv

/*
 * O Continuar e as capas da HOME (refatoração G, frente A passo 3, 02/12/2026: saiu da MainActivity só mudando de
 * arquivo): a linha de baixo de cada app, a capa do app em foco, o último canal/série/filme com o programa de agora e
 * a arte dos atalhos TV, Séries e Filmes. Extensões da MainActivity no mesmo pacote.
 */

/** "T1 E2" (como fica gravado) vira "Temporada 1, episódio 2": sigla é jargão (crítica de design 19/11/2026). */
internal fun MainActivity.epLegivel(e: String): String {
    val m = Regex("""^T(\d+) ?E(\d+)$""").find(e.trim()) ?: return e
    return getString(R.string.serie_ep_longo, m.groupValues[1].toInt(), m.groupValues[2].toInt())
}

internal fun MainActivity.duracaoTexto(min: Int): String {
    val h = min / 60; val m = min % 60
    return when { h == 0 -> "$m min"; m == 0 -> "$h h"; else -> "$h h $m min" }
}

/**
 * Linha de baixo de um app (dono, 10/11/2026, opção A): uma frase curta escrita à mão para os apps desta TV
 * ([DESCRICAO_APPS]); para app novo, a categoria que ele declara no idioma da TV (ex.: "Vídeo"); sem nada, "App".
 * (Medido: YouTube, Netflix e cia. não declaram categoria, por isso a tabela.)
 */
internal fun MainActivity.subApp(pacote: String, nome: String): String {
    // Ideia 13 (14/11/2026): entre a frase à mão e a categoria, a ficha do painel (FrasesApps decide).
    val c = categoria(pacote)
    val frase = FrasesApps.escolher(pacote, nome, MainActivity.DESCRICAO_APPS[pacote]?.let { getString(it) }, MainActivity.fichasHome,
        resources.configuration.locales[0].language == "pt",
        if (c >= 0) ApplicationInfo.getCategoryTitle(this, c)?.toString() else null) ?: getString(R.string.home_destaque_app)
    // A mão da Sofy no cartão (ideia 15): pronto para abrir (ela preparou a memória) ou ligando só quando abrir.
    val mao = when (br.paulo.tvlauncher.observer.AppProfileTv.hand[pacote]) {
        br.paulo.tvlauncher.observer.AppProfileTv.Hand.READY -> getString(R.string.sofy_hand_ready)
        br.paulo.tvlauncher.observer.AppProfileTv.Hand.ON_DEMAND -> getString(R.string.sofy_hand_on_demand)
        br.paulo.tvlauncher.observer.AppProfileTv.Hand.HOUR -> getString(R.string.sofy_hand_hour)
        null -> null
    }
    return if (mao == null) frase else "$frase · $mao"
}

/** Lê o banner (ou a cor do ícone) de um app. Roda em qualquer thread; o resultado vai para [capas]. */
internal fun MainActivity.lerCapa(pacote: String, icone: Drawable?): Pair<Bitmap?, IntArray> =
    HomeAppArt.cover(this, pacote, icone).also { capasDaHome.porPacote[pacote] = it }   // HomeAppArt (HOME passo 2)

internal fun MainActivity.mostrarCapaDoApp(pacote: String, icone: Drawable?) {
    capasDaHome.pedida = pacote
    synchronized(capasDaHome.recentes) { br.paulo.tvlauncher.home.CoverKeep.touch(capasDaHome.recentes, pacote) }
    val pronta = capasDaHome.porPacote[pacote]
    if (pronta != null) { capa.mostrar(pronta.first, if (pronta.first == null) pronta.second else null); return }
    // Ainda não lida (app novo, a leitura antecipada não chegou nele, ou a capa saiu por apararCapas): lê fora e mostra
    // se o foco ainda for dele.
    filaApps.execute {
        val (img, cores) = lerCapa(pacote, icone)
        ui.post { if (!isDestroyed && capasDaHome.pedida == pacote) capa.mostrar(img, if (img == null) cores else null) }
        apararCapas()
    }
}

/**
 * Solta as capas com imagem que não ficam (04/12/2026, CoverKeep: as últimas em foco, as mais usadas e a do jogo do
 * card Jogos). Só a imagem pesa: capa sem banner (só as cores) fica. Roda na fila dos apps, depois dos ícones da cruz,
 * que desenham o banner a partir da capa (preencherApps lê de novo as que faltam antes de fazê-los).
 */
internal fun MainActivity.apararCapas() {
    val manter = synchronized(capasDaHome.recentes) {
        br.paulo.tvlauncher.home.CoverKeep.keep(capasDaHome.recentes.toList(), capasDaHome.porUso, extrasCruz.ultimoJogo?.first)
    }
    for ((p, c) in capasDaHome.porPacote) if (c.first != null && p !in manter) capasDaHome.porPacote.remove(p)
}

internal fun MainActivity.preencherContinuar() {
    filaApps.execute {
        val temTv = PlayerArmazem.temContas(this)
        val ultimo = if (temTv) PlayerArmazem.ultimo(this)?.takeIf { ultimoLiberado(it) }?.let { programasDeAgora(it) } else null
        // Séries e Filmes: conta Xtream, ou lista M3U que traz filmes/episódios (ideia 26). fontes() decifra: fora da tela.
        val temVod = temTv && PlayerCarga.temVod(this)
        continuarCruz.infantil = runCatching { PlayerArmazem.parental(this).infantil }.getOrDefault(false)
        extrasCruz.gravando = if (temTv) Gravacoes.resumoParaHome(this) else null
        // Os "apps recentes" saíram desta linha (10/11/2026, dono: "por que esses cards repetem os apps de baixo?").
        // A linha de apps já vem ordenada por uso recente, então os 4 recentes eram sempre os 4 primeiros apps de
        // baixo, em tamanho grande. E o "continuar assistindo" de verdade de Netflix/YouTube não é alcançável: a
        // tabela Watch Next do Android está vazia nesta TV (medido: content query watch_next_program = vazio).
        // Ficha e arte do último filme/série (gravadas por FilmesActivity/SeriesActivity ao tocar). Só com catálogo.
        val filme = if (temVod) PlayerArmazem.capaHome(this, serie = false) else null
        val serie = if (temVod) PlayerArmazem.capaHome(this, serie = true) else null
        capasDaHome.fichaFilme = filme?.ficha
        capasDaHome.fichaSerie = serie?.ficha
        capasDaHome.posicoes = if (temVod) PlayerArmazem.posicoes(this) else emptyMap()
        // "Para ver" (#1583): os interesses de filmes e séries do perfil contra o catálogo em cache (soCache: nunca baixa).
        // Modo infantil não mostra o cartão: a lista vem de fora e não passa pelas categorias dos pais.
        capasDaHome.paraVer = if (temVod && !continuarCruz.infantil && br.paulo.tvlauncher.home.CruzOnda3.ligado(this, br.paulo.tvlauncher.home.CruzOnda3.CHAVE_PARAVER)) runCatching {
            val pf = PlayerArmazem.interesses(this, series = false); val ps = PlayerArmazem.interesses(this, series = true)
            if (pf.isEmpty() && ps.isEmpty()) null else br.paulo.tvlauncher.player.ParaVer.escolher(
                if (pf.isEmpty()) emptyList() else PlayerCarga.filmes(this, soCache = true),
                if (ps.isEmpty()) emptyList() else PlayerCarga.series(this, soCache = true),
                pf, ps, capasDaHome.posicoes.filterValues { it.ms > 0 }.keys)
        }.getOrNull() else null
        // "Continuar nos outros apps" (Watch Next): mesma chave do "Para ver" (CHAVE_PARAVER); fora do modo infantil (o conteúdo
        // vem de outros apps e não passa pelas categorias dos pais). Tabela vazia (Google TV da Sala) = sem cartão.
        capasDaHome.outros = if (!continuarCruz.infantil && br.paulo.tvlauncher.home.CruzOnda3.ligado(this, br.paulo.tvlauncher.home.CruzOnda3.CHAVE_PARAVER)) runCatching {
            val c = br.paulo.tvlauncher.home.WatchNextTv.cartoesContinuar(br.paulo.tvlauncher.home.WatchNextTv.ler(this).getOrDefault(emptyList()), packageName)
            c.firstOrNull()?.let { p ->
                val app = runCatching { packageManager.getApplicationInfo(p.programa.pacote, 0).loadLabel(packageManager).toString() }.getOrDefault(p.programa.pacote)
                br.paulo.tvlauncher.home.HomeCoverState.OutrosApps(p, app, c.size)
            }
        }.getOrNull() else null
        if (cruz != null) lerContinuarCruz()
        // Data do ultimo.json lida aqui, fora da tela (DiscoNaTelaTest, 04/12/2026): antes era lida no desenhar.
        val ultimoEm = runCatching { java.io.File(java.io.File(filesDir, "player"), "ultimo.json").lastModified() }.getOrDefault(0L)
        ui.post { if (!isDestroyed) desenharContinuar(temTv, temVod, ultimo, ultimoEm) }
        // Plugins (degrau 3, PluginsTv): desenha já com os cartões da última leitura e só redesenha se mudaram. Sem
        // plugin permitido, cartoes() volta na hora; com plugin, cada um tem 2 s de prazo (aqui, fora da tela).
        val novos = PluginsTv.cartoes(this)
        if (novos != deFora.plugins) {
            // Imagens dos cartões v2: lidas aqui, fora da tela, antes de trocar a lista (a HOME só desenha o que já tem).
            deFora.imagensPlugin = novos.mapNotNull { c -> c.imagem?.let { u -> (deFora.imagensPlugin[c.pacote + "|" + u] ?: PluginsTv.imagem(this, c))?.let { c.pacote + "|" + u to it } } }.toMap()
            deFora.plugins = novos; ui.post { if (!isDestroyed) desenharContinuar(temTv, temVod, ultimo, ultimoEm) }
        }
        carregarArte(IconeApp.Tipo.FILMES, filme)
        carregarArte(IconeApp.Tipo.SERIES, serie)
    }
}

/**
 * O card TV com o programa de AGORA (12/11/2026, dono: "TV não mostra nada diferente"): os programas que o player
 * gravou no ultimo.json envelhecem (o player foi aberto horas atrás). Aqui lê o guia em cache (guia.db, só leitura,
 * nunca baixa) para o canal e troca pelos próximos de agora. Sem guia, ou canal sem guia: fica o que veio.
 * Roda na fila dos apps. Canal de ultimo.json antigo (sem guiaId): procura na lista em cache, uma vez por canal.
 */
internal fun MainActivity.programasDeAgora(u: PlayerArmazem.Ultimo): PlayerArmazem.Ultimo {
    val agora = System.currentTimeMillis()
    if (u.programas.any { it.inicio <= agora && agora < it.fim }) return u   // o gravado ainda vale
    val guiaId = u.guiaId.ifEmpty {
        extrasCruz.guiaIdAchado?.takeIf { it.first == u.id }?.second ?: run {
            val canais = runCatching { PlayerCarga.canaisDoCache(this) }.getOrNull()
            val achado = canais?.firstOrNull { it.id == u.id }?.guiaId.orEmpty()
            // Só guarda o que a lista respondeu de verdade. Lista ainda ausente (pen drive do catálogo não montado no
            // boot, 1º download) não fixa "" até recriar a HOME: tenta de novo na próxima volta (caça r26, home_split-7).
            if (!canais.isNullOrEmpty()) extrasCruz.guiaIdAchado = u.id to achado
            achado
        }
    }
    if (guiaId.isEmpty()) return u
    val novos = runCatching { PlayerCarga.guiaDoCache(this, setOf(guiaId)).proximos(guiaId, agora, 4) }.getOrNull()
    if (novos.isNullOrEmpty()) atualizarGuiaNoFundo()
    return if (novos.isNullOrEmpty()) u else u.copy(programas = novos)
}

/**
 * O guia acabou (visto na Sala, 19/11/2026: a TV ficou o dia sem abrir o player e o item TV perdeu o "No ar"; o guia
 * cobre só ~14 h e só o player o baixava). A HOME pede o guia de novo, fora da tela: [PlayerCarga.guia] só baixa se
 * estiver velho ou sem nada passando agora, e no máximo 1 vez por hora; daqui também 1 pedido por hora. Pronto, o
 * Continuar é lido de novo.
 */
internal fun MainActivity.atualizarGuiaNoFundo() {
    val agora = System.currentTimeMillis()
    if (ClockAge.of(extrasCruz.guiaPedidoEm, agora) < 3_600_000L) return
    extrasCruz.guiaPedidoEm = agora
    Fundo.rodar("guia-home") {
        val canais = runCatching { PlayerCarga.canaisDoCache(this) }.getOrDefault(emptyList())
        if (canais.isEmpty()) return@rodar
        if (runCatching { PlayerCarga.guia(this, canais) }.isSuccess) ui.post { if (!isDestroyed) preencherContinuar() }
    }
}

/**
 * Baixa (ou lê do cache de disco do player) a arte de um card: a 1ª cena (backdrop, larga) ou o pôster. Roda na fila
 * dos apps. Só refaz quando o endereço muda (outro filme/série). Pronta, troca o fundo se o card estiver em foco.
 */
internal fun MainActivity.carregarArte(tipo: IconeApp.Tipo, c: PlayerArmazem.CapaHome?) {
    val url = c?.cenas?.firstOrNull() ?: c?.poster.orEmpty()
    if (url.isEmpty()) { capasDaHome.arteAtalho.remove(tipo); return }
    if (capasDaHome.arteAtalho[tipo]?.first == url) return
    // 640 px: a capa é desenhada em 300 dp (metade, ampliada 2x) e escurecida; mais que isso só gasta memória.
    val img = PlayerLogos.bitmapAgora(this, url, MainActivity.LARGURA_ARTE, opaco = true) ?: return
    capasDaHome.arteAtalho[tipo] = url to img
    // Em foco é o item da cruz (a cruz é uma view só): a tag de view que isto lia sumiu com a HOME de fileiras e a arte
    // que chegava depois do foco só aparecia ao sair e voltar (caça r26, home_split-1).
    ui.post { if (!isDestroyed && !capa.desligada && cruz?.itemAtual()?.let { tipoDaCapa(it.id) } == tipo) mostrarCapaAtalho(tipo) }
}

/**
 * O card de Assistir por trás de um item da cruz (o do Continuar de cada mundo também), ou null quando a capa é outra
 * (app, jogo, degradê). Uma regra só para [arteDoItem] e para a arte que fica pronta depois ([carregarArte]).
 */
internal fun tipoDaCapa(idCruz: String): IconeApp.Tipo? = when (idCruz.removePrefix(br.paulo.tvlauncher.home.PREFIXO_CONTINUAR)) {
    "tv", "c:tv" -> IconeApp.Tipo.TV
    "series", "c:serie" -> IconeApp.Tipo.SERIES
    "filmes", "c:filme" -> IconeApp.Tipo.FILMES
    "rede" -> IconeApp.Tipo.REDE
    "central" -> IconeApp.Tipo.JOGOS
    else -> null
}

/** Fundo de um card de Assistir: o ícone grande, ou o degradê da cor enquanto ele não fica pronto. Parado, sem zoom. */
internal fun MainActivity.mostrarCapaAtalho(tipo: IconeApp.Tipo) {
    capasDaHome.pedida = null
    // Jogos: o banner (logo oficial) do jogo usado por último, como o de um app em foco. Sem jogo usado, o controle.
    if (tipo == IconeApp.Tipo.JOGOS) extrasCruz.ultimoJogo?.first?.let { p -> capasDaHome.porPacote[p]?.first?.let { capa.mostrar(it, null); return } }
    // Séries e Filmes: a arte do último título, grande à direita (12/11/2026). Sem arte, o ícone como os outros.
    capasDaHome.arteAtalho[tipo]?.second?.let { capa.mostrar(it, null, arte = true); return }
    // Sem arte não vai o ícone gigante esmaecido atrás do foco (crítica de design 19/11/2026: cruzava o eixo
    // e encostava no mundo da direita). Fica o fundo limpo.
    capa.esconder()
}

/**
 * O último canal ainda pode aparecer no "Continuar"? A mesma regra do player (PlayerFiltro.podeIrParaHome): nada de
 * canal bloqueado pelo controle parental nem fora do modo infantil, que podem ter sido ligados DEPOIS de o canal
 * ser gravado. Sem parental valendo, não lê a lista (o player já conferiu ao gravar, e a HOME precisa abrir rápido).
 * Roda fora da thread da tela (filaApps): a lista de canais pode ter milhares de linhas.
 */
internal fun MainActivity.ultimoLiberado(u: PlayerArmazem.Ultimo): Boolean {
    val parental = PlayerArmazem.parental(this)
    if (!parental.ativo) return true
    // Ler e montar a lista inteira (dezenas de milhares de canais) a cada volta à HOME pesava na TV de 32 bits (#554).
    // O veredito só muda quando muda o canal ou um arquivo do player (listas, parental, grupos): guarda o último.
    // As listas podem estar no pen drive (PlayerArmazem.pastaCatalogo, 29/11/2026): entram na chave também.
    val pastaPlayer = java.io.File(filesDir, "player")
    val catalogo = PlayerArmazem.pastaCatalogo(this)
    val arquivos = pastaPlayer.listFiles().orEmpty().toList() +
        (if (catalogo.absolutePath == pastaPlayer.absolutePath) emptyList() else catalogo.listFiles().orEmpty().toList())
    val chave = u.id + "|" + (arquivos
        .filter { it.isFile && it.name != "ultimo.json" }.sortedBy { it.name }
        .joinToString(",") { "${it.name}:${it.length()}:${it.lastModified()}" })
    MainActivity.liberadoMemo?.let { (k, v) -> if (k == chave) return v }
    val canais = runCatching { PlayerCarga.canaisDoCache(this) }.getOrDefault(emptyList())
    val ocultas = PlayerFiltro.ocultasEfetivas(canais, PlayerArmazem.gruposEscondidos(this), PlayerArmazem.gruposLiberados(this))
    return PlayerFiltro.ultimoPodeAparecer(u.id, canais.firstOrNull { it.id == u.id }, ocultas, parental)
        .also { MainActivity.liberadoMemo = chave to it }
}

/** O que preencherContinuar leu (TV, Séries/Filmes, último canal) chega à cruz, na thread da tela. */
internal fun MainActivity.desenharContinuar(temTv: Boolean, temVod: Boolean, ultimo: PlayerArmazem.Ultimo?, ultimoEm: Long) {
    continuarCruz.ultimoTv = ultimo; continuarCruz.temTv = temTv; continuarCruz.temVod = temVod; continuarCruz.lido = true
    // Quando a TV foi vista por último (o player regrava o ultimo.json a cada troca de canal): ordena o Continuar de Assistir.
    continuarCruz.ultimoTvEm = ultimoEm
    atualizarCruz()
}
