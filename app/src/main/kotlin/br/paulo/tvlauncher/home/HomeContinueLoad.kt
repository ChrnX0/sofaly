package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.logFailure
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.LauncherApp
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.carregarArte
import br.paulo.tvlauncher.lerContinuarCruz
import br.paulo.tvlauncher.observer.AfterFirstFrame
import br.paulo.tvlauncher.player.Gravacoes
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.PlayerFiltro
import br.paulo.tvlauncher.player.filmes
import br.paulo.tvlauncher.player.series
import br.paulo.tvlauncher.player.temVod

/**
 * A carga do Continuar da HOME: o que [preencherContinuar] lê fora da tela (TV, Séries/Filmes, "Para ver", plugins),
 * o programa de agora do último canal com o guia em cache, o pedido do guia no fundo, a regra do controle parental
 * para o último canal e a entrega à cruz ([desenharContinuar]). Saíram de HomeCovers.kt em 08/12/2026 sem mudar nada;
 * as capas e a arte dos atalhos ficam lá.
 */
internal fun MainActivity.preencherContinuar() {
    filaContinuar.execute {
        marcarBoot("continuar começou")
        val temTv = PlayerArmazem.temContas(this)
        val ultimo = if (temTv) PlayerArmazem.ultimo(this)?.takeIf { ultimoLiberado(it) }?.let { programasDeAgora(it) } else null
        // Séries e Filmes: conta Xtream, ou lista M3U que traz filmes/episódios (ideia 26). fontes() decifra: fora da tela.
        val temVod = temTv && PlayerCarga.temVod(this)
        continuarCruz.infantil = runCatching { PlayerArmazem.parental(this).infantil }.logFailure("TvLauncher.Continuar", "parental").getOrDefault(true)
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
        marcarBoot("continuar fichas")
        // Os cartões dos apps (AppChannels: consulta ao provedor de TV do sistema) ficam para DEPOIS da 1ª entrega à cruz
        // (14/12/2026): no boot da Sala (log-boot-2080a) "fichas" → "lido" levou 3 s, com o provedor ainda frio, e o 1º
        // rótulo da cruz esperava. Os cartões entram no FIM da coluna do mundo, então o item em foco não muda.
        if (cruz != null) lerContinuarCruz(cartoes = false)
        // Data do ultimo.json lida aqui, fora da tela (DiscoNaTelaTest, 04/12/2026): antes era lida no desenhar.
        val ultimoEm = runCatching { java.io.File(java.io.File(filesDir, "player"), "ultimo.json").lastModified() }.getOrDefault(0L)
        marcarBoot("continuar lido")
        ui.post { if (!isDestroyed) desenharContinuar(temTv, temVod, ultimo, ultimoEm) }
        // O que só acrescenta um cartão ("Para ver", outros apps) vem DEPOIS da 1ª entrega à cruz (11/12/2026): no boot da
        // Sala o 1º rótulo da cruz (e a 1ª fala do LER_FOCO) saía 2-5,5 s depois do 1º foco, esperando esta fila inteira.
        // Só redesenha se algum dos dois mudou.
        val paraVerAntes = capasDaHome.paraVer; val outrosAntes = capasDaHome.outros
        // Card não é data class: compara pelo que a cruz mostra, senão toda volta à HOME redesenharia duas vezes.
        fun chaveCartoes() = deFora.apps.map { listOf(it.id, it.titulo, it.detalhe, it.canal, it.poster) }
        val cartoesAntes = chaveCartoes()
        if (cruz != null) {
            val t0 = android.os.SystemClock.uptimeMillis()
            deFora.apps = br.paulo.tvlauncher.home.AppChannels.ler(this)
            br.paulo.tvlauncher.observer.WakeTrace.custo("cartoes_apps", t0)   // só anota dentro de um acordar
        }
        marcarBoot("continuar cartões")
        // "Para ver" (#1583): os interesses de filmes e séries do perfil contra o catálogo em cache (soCache: nunca baixa).
        // Modo infantil não mostra o cartão: a lista vem de fora e não passa pelas categorias dos pais.
        capasDaHome.paraVer = if (temVod && !continuarCruz.infantil && br.paulo.tvlauncher.home.CruzOnda3.ligado(this, br.paulo.tvlauncher.home.CruzOnda3.CHAVE_PARAVER)) runCatching {
            val pf = PlayerArmazem.interesses(this, series = false); val ps = PlayerArmazem.interesses(this, series = true)
            if (pf.isEmpty() && ps.isEmpty()) null else br.paulo.tvlauncher.player.ParaVer.escolher(
                if (pf.isEmpty()) emptyList() else PlayerCarga.filmes(this, soCache = true),
                if (ps.isEmpty()) emptyList() else PlayerCarga.series(this, soCache = true),
                pf, ps, capasDaHome.posicoes.filterValues { it.ms > 0 }.keys)
        }.logFailure("TvLauncher.Continuar", "ultimo").getOrNull() else null
        // "Continuar nos outros apps" (Watch Next): chave própria, desligada de fábrica (CHAVE_OUTROS); fora do modo infantil (o conteúdo
        // vem de outros apps e não passa pelas categorias dos pais). Tabela vazia (Google TV da Sala) = sem cartão.
        capasDaHome.outros = if (!continuarCruz.infantil && br.paulo.tvlauncher.home.CruzOnda3.ligado(this, br.paulo.tvlauncher.home.CruzOnda3.CHAVE_OUTROS)) runCatching {
            val c = br.paulo.tvlauncher.home.WatchNextTv.cartoesContinuar(br.paulo.tvlauncher.home.WatchNextTv.ler(this).getOrDefault(emptyList()), packageName)
            c.firstOrNull()?.let { p ->
                val app = runCatching { packageManager.getApplicationInfo(p.programa.pacote, 0).loadLabel(packageManager).toString() }.getOrDefault(p.programa.pacote)
                br.paulo.tvlauncher.home.HomeCoverState.OutrosApps(p, app, c.size)
            }
        }.logFailure("TvLauncher.Continuar", "programas").getOrNull() else null
        marcarBoot("continuar extras")
        if (capasDaHome.paraVer != paraVerAntes || capasDaHome.outros != outrosAntes || chaveCartoes() != cartoesAntes)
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
            val canais = runCatching { PlayerCarga.canaisDoCache(this) }.logFailure("TvLauncher.Continuar", "canais").getOrNull()
            val achado = canais?.firstOrNull { it.id == u.id }?.guiaId.orEmpty()
            // Só guarda o que a lista respondeu de verdade. Lista ainda ausente (pen drive do catálogo não montado no
            // boot, 1º download) não fixa "" até recriar a HOME: tenta de novo na próxima volta (caça r26, home_split-7).
            if (!canais.isNullOrEmpty()) extrasCruz.guiaIdAchado = u.id to achado
            achado
        }
    }
    if (guiaId.isEmpty()) return u
    val novos = runCatching { PlayerCarga.guiaDoCache(this, setOf(guiaId)).proximos(guiaId, agora, 4) }.logFailure("TvLauncher.Continuar", "guia").getOrNull()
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
    // Ler a lista de canais e o guia custa ~100 ms de CPU: na abertura a frio isso caía no 1º quadro (trace da Sala, 09/12/2026).
    // Espera o 1º quadro da HOME (teto ADIAR_MS); depois dele o bloco roda na hora.
    AfterFirstFrame.run(LauncherApp.ADIAR_MS) {
        if (!isDestroyed) Fundo.rodar("guia-home") {
            val canais = runCatching { PlayerCarga.canaisDoCache(this) }.logFailure("TvLauncher.Continuar", "canais").getOrDefault(emptyList())
            if (canais.isEmpty()) return@rodar
            if (runCatching { PlayerCarga.guia(this, canais) }.isSuccess) ui.post { if (!isDestroyed) preencherContinuar() }
        }
    }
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
    HomeConstants.liberadoMemo?.let { (k, v) -> if (k == chave) return v }
    val canais = runCatching { PlayerCarga.canaisDoCache(this) }.logFailure("TvLauncher.Continuar", "canais").getOrDefault(emptyList())
    val ocultas = PlayerFiltro.ocultasEfetivas(canais, PlayerArmazem.gruposEscondidos(this), PlayerArmazem.gruposLiberados(this))
    return PlayerFiltro.ultimoPodeAparecer(u.id, canais.firstOrNull { it.id == u.id }, ocultas, parental)
        .also { HomeConstants.liberadoMemo = chave to it }
}

/** O que preencherContinuar leu (TV, Séries/Filmes, último canal) chega à cruz, na thread da tela. */
internal fun MainActivity.desenharContinuar(temTv: Boolean, temVod: Boolean, ultimo: PlayerArmazem.Ultimo?, ultimoEm: Long) {
    continuarCruz.ultimoTv = ultimo; continuarCruz.temTv = temTv; continuarCruz.temVod = temVod; continuarCruz.lido = true
    // Quando a TV foi vista por último (o player regrava o ultimo.json a cada troca de canal): ordena o Continuar de Assistir.
    continuarCruz.ultimoTvEm = ultimoEm
    atualizarCruz()
}

/**
 * Etapas da 1ª carga do Continuar no log (`TvLauncher.Voz` "boot: ... em +N ms do processo", uma vez por processo), ao
 * lado do 1º foco e do 1º rótulo da cruz: dizem qual leitura segura o rótulo no boot.
 */
private fun marcarBoot(etapa: String) = br.paulo.tvlauncher.input.VozFoco.marcar(etapa)
