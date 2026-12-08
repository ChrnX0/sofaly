package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.HomeConstants
import br.paulo.tvlauncher.home.AppsEmDisco
import android.util.Log
import br.paulo.tvlauncher.family.Uso
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.home.AllAppsScreen
import br.paulo.tvlauncher.home.Grade
import br.paulo.tvlauncher.home.HomeAppLoader
import br.paulo.tvlauncher.home.HomeAppLoader.Item
import br.paulo.tvlauncher.home.montarTodos
import br.paulo.tvlauncher.home.atualizarCruz
import br.paulo.tvlauncher.observer.LevezaTv
import br.paulo.tvlauncher.observer.MedidasTv
import br.paulo.tvlauncher.observer.Placar

/*
 * A carga dos apps da HOME (refatoração G, frente A passo 3, 02/12/2026: saiu da MainActivity só mudando de arquivo):
 * ler os apps fora da tela, desenhar primeiro o que ficou guardado no disco, guardar a lista nova e reorganizar a
 * cruz quando ela muda. Extensões da MainActivity no mesmo pacote.
 */

internal fun MainActivity.preencherApps() {
    // Carregar os apps (PackageManager + ícone redondo de cada um) roda FORA da thread da tela (04/11/2026: um ANR de
    // 5 s tinha iconeRedondo na pilha da thread principal, no 1º onResume do processo). Só o desenho volta para ela.
    val t0 = android.os.SystemClock.elapsedRealtime()
    filaApps.execute {
        // Abertura a frio (item 27, Brainstorm 26/11): desenha já com a lista guardada em disco e troca depois.
        if (HomeConstants.cacheApps.isEmpty()) runCatching { desenharDoDisco(t0) }
        val carga = HomeAppLoader.load(this)   // cacheApps é compartilhado com a fila de uma HOME recriada: ConcurrentHashMap
        val todos = carga.apps
        // APK novo: a capa e o ícone da cruz guardados podem ser a arte antiga (home-6); app desinstalado sai também.
        // O banner da grade Todos os apps também (caça 02/12/2026): o loadBanner dela lê bannersTodos antes das capas.
        for (p in carga.staleArt) { capasDaHome.porPacote.remove(p); iconesDaCruz.bitmapApp.remove(p); bannersTodos.remove(p) }
        val pacotes = todos.map { it.pacote }.toSet()
        capasDaHome.porPacote.keys.retainAll(pacotes)
        bannersTodos.keys.retainAll(pacotes)
        val doJogos = todos.filter { JogosTv.ehJogo(this, it.pacote) }
        // Uso recente também aqui fora (04/11/2026): antes rodava na thread da tela.
        val uso = if (Config.ORDENAR_POR_USO_RECENTE) Uso.ultimoUso(this) else emptyMap()
        // Card Jogos em foco (esboço A, 14/11/2026): o fundo é o banner oficial do jogo usado por último.
        extrasCruz.ultimoJogo = Jogos.ultimoUsado(doJogos.map { it.pacote }, uso)?.let { p -> p to doJogos.first { it.pacote == p }.nome }
        // Lê ANTES de desenhar as capas que faltam: as que ficam à mão (CoverKeep: mais usados, últimos em foco, jogo do
        // card Jogos) e as de quem ainda não tem o ícone da cruz neste estilo, que desenha o banner a partir dela.
        // As outras (04/12/2026) não são lidas a cada volta à HOME: a do app em foco vem por mostrarCapaDoApp.
        capasDaHome.porUso = todos.sortedByDescending { uso[it.pacote] ?: 0L }.map { it.pacote }
        val aMao = synchronized(capasDaHome.recentes) { br.paulo.tvlauncher.home.CoverKeep.keep(capasDaHome.recentes.toList(), capasDaHome.porUso, extrasCruz.ultimoJogo?.first) }
        for (app in todos) if (!capasDaHome.porPacote.containsKey(app.pacote) && (app.pacote in aMao || precisaIconeCruz(app)))
            runCatching { lerCapa(app.pacote, app.icone) }
        // Ícones da cruz no estilo escolhido (banner, redondo, solto): feitos aqui, fora da tela, uma vez por app.
        for (app in todos) prepararIconeCruz(app)
        iconesDaCruz.bitmapApp.keys.retainAll(todos.map { it.pacote }.toSet())
        // As capas já serviram aos ícones da cruz: ficam só as mais à mão (memória da HOME, 04/12/2026).
        apararCapas()
        val t1 = android.os.SystemClock.elapsedRealtime()
        // Depois do desenho, na mesma fila. Se a HOME já foi destruída (recriar() no meio da carga), a fila está
        // fechada e execute() jogaria RejectedExecutionException nesta thread, derrubando o processo: grava aqui mesmo.
        try { filaApps.execute { runCatching { guardarNoDisco(todos, uso) } } }
        catch (_: java.util.concurrent.RejectedExecutionException) { runCatching { guardarNoDisco(todos, uso) } }
        ui.post {
            if (isDestroyed) return@post
            val mudou = carga.staleArt.isNotEmpty() || instalados.map { it.pacote } != todos.map { it.pacote }
            instalados = todos
            ultimoUso = uso   // reorganizar() reaproveita este mapa até a próxima volta à HOME
            visiveis = HomeAppLoader.visible(this, instalados, ultimoUso)
            atualizarCruz()
            // Grade Todos os apps aberta e a lista mudou (desinstalado, congelado, instalado): redesenha com a lista nova.
            // Antes o card do app removido ficava na grade até reabri-la (caça 02/12/2026).
            if (todosAbertos && mudou) montarTodos((currentFocus?.tag as? AllAppsScreen.Card)?.pkg)
            // Medir para não deixar crescer: a thread da tela também atende as teclas do controle.
            val desenhou = android.os.SystemClock.elapsedRealtime() - t1
            android.util.Log.i("TvLauncher.Apps", "preencherApps: carregar=${t1 - t0} ms (fora da tela), desenhar=$desenhou ms")
            LevezaTv.anotarHome(t1 - t0, desenhou)   // números de leveza (degrau 2): `EXTRAS --es o leveza`
            // Placar (elevação 2.1, pilar 1): volta à HOME até os apps desenhados; e, na 1ª vez do processo, desde
            // o processo nascer (a TV ligou ou o launcher reiniciou).
            MedidasTv.anotar(this, Placar.Chave.HOME, t1 - t0 + desenhou)
            val fria = !HomeConstants.homeFriaMedida
            Fundo.rodar("prehome") { runCatching { br.paulo.tvlauncher.observer.AppProfileTv.homeShown(this, fria) } }
            if (!HomeConstants.homeFriaMedida) {
                HomeConstants.homeFriaMedida = true
                MedidasTv.anotar(this, Placar.Chave.HOME_FRIA, android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis())
            }
        }
    }
}

/**
 * Item 27 (Brainstorm 26/11): na 1ª volta à HOME do processo, desenha com a lista do disco (AppsEmDisco) e semeia
 * os caches com ela; o HomeAppLoader.load logo depois reaproveita cada app cuja chave (APK) não mudou.
 */
internal fun MainActivity.desenharDoDisco(t0: Long) {
    val (estilo, lidos) = AppsEmDisco.ler(this) ?: return
    if (lidos.isEmpty()) return
    val mesmoEstilo = estilo == iconesDaCruz.estiloApp.name
    val itens = lidos.map { l ->
        val r = l.registro
        HomeAppLoader.rememberCategory(r.pacote, r.categoria)
        if (!r.pacote.startsWith("entrada:")) JogosTv.primar(this, r.pacote, r.categoria)
        if (r.doPacote) HomeConstants.iconeDePacote += r.pacote
        if (mesmoEstilo && l.cruz != null) iconesDaCruz.bitmapApp[r.pacote] = iconesDaCruz.estiloApp to l.cruz!!
        Item(r.pacote, r.nome, android.graphics.drawable.BitmapDrawable(resources, l.icone)).also { HomeConstants.cacheApps[r.pacote] = r.chave to it }
    }
    val uso = lidos.filter { it.registro.uso > 0 }.associate { it.registro.pacote to it.registro.uso }
    val t1 = android.os.SystemClock.elapsedRealtime()
    ui.post {
        if (isDestroyed || instalados.isNotEmpty()) return@post   // o carregamento de verdade já chegou
        instalados = itens
        ultimoUso = uso
        visiveis = HomeAppLoader.visible(this, instalados, ultimoUso)
        atualizarCruz()
        android.util.Log.i("TvLauncher.Apps", "preencherApps: do disco=${t1 - t0} ms (${itens.size} apps), desenhar=${android.os.SystemClock.elapsedRealtime() - t1} ms")
    }
}

internal fun MainActivity.guardarNoDisco(todos: List<Item>, uso: Map<String, Long>) {
    val regs = todos.mapNotNull { item ->
        val chave = HomeConstants.cacheApps[item.pacote]?.first ?: return@mapNotNull null
        Triple(AppsEmDisco.Registro(item.pacote, item.nome, chave, HomeAppLoader.knownCategory(item.pacote) ?: -1, item.pacote in HomeConstants.iconeDePacote,
            uso[item.pacote] ?: 0L), item.icone, iconesDaCruz.bitmapApp[item.pacote]?.takeIf { it.first == iconesDaCruz.estiloApp }?.second)
    }
    val ass = AppsEmDisco.assinatura(regs.map { it.first }, iconesDaCruz.estiloApp.name, regs.filter { it.third != null }.map { it.first.pacote }.toSet())
    if (ass == assinaturaDisco) return
    // Só marca como gravado se gravou (disco cheio, por exemplo): senão a próxima volta à HOME tenta de novo.
    if (AppsEmDisco.gravar(this, iconesDaCruz.estiloApp.name, regs)) assinaturaDisco = ass
}

/** Só reorganiza (ordem, ocultos) com os apps já carregados: síncrono, quem chama lê [visiveis] em seguida. */
internal fun MainActivity.reorganizar() {
    visiveis = HomeAppLoader.visible(this, instalados, ultimoUso)
    atualizarCruz()
}
