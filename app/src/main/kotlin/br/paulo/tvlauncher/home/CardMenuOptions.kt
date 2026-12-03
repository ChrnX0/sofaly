package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.atualizarAposMudanca
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import br.paulo.tvlauncher.AvisoTv
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.listen.TocandoAgoraTv
import br.paulo.tvlauncher.family.PinNaTela
import br.paulo.tvlauncher.resources.R

// O menu do card na HOME (bloco 4, 26/11/2026): as linhas que dependem da MainActivity. Os dados (abrir ao ligar,
// trava por PIN, atalhos do app) moram no CardMenu, no :ui.

/** As linhas novas do menu do card (bloco 4). [primeiras] vão no topo; [ultimas] antes de desinstalar. */
internal fun MainActivity.opcoesDoCard(pacote: String): Pair<List<MainActivity.Opcao>, List<MainActivity.Opcao>> {
    val primeiras = mutableListOf(MainActivity.Opcao(getString(R.string.rw_abrir)) { abrir(pacote) })
    val atalhos = CardMenu.shortcuts(this, pacote)
    if (atalhos.isNotEmpty()) primeiras += MainActivity.Opcao(getString(R.string.rw_atalhos)) {
        menuAberto = Estilo.lista(this, getString(R.string.rw_atalhos), atalhos.map { (it.shortLabel ?: it.id).toString() }) { i ->
            val s = atalhos[i]
            // App travado: o PIN antes, aqui, para o atalho abrir no destino escolhido (e não na tela principal).
            if (CardMenu.isLocked(this, pacote)) TravaCartaoTv.pedirEAbrir(this, pacote) { if (!CardMenu.openShortcut(this, s)) cruz?.naoAbriu() }
            else if (!CardMenu.openShortcut(this, s)) cruz?.naoAbriu()
        }
    }
    // Mídia (bloco 7): com o app tocando algo, o menu dele controla a reprodução sem abrir o app
    TocandoAgoraTv.controlador(this, pacote)?.let { mc ->
        val tocando = mc.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING
        primeiras += MainActivity.Opcao(getString(if (tocando) R.string.rw_pausar else R.string.rw_tocar)) {
            runCatching { if (tocando) mc.transportControls.pause() else mc.transportControls.play() }
        }
        primeiras += MainActivity.Opcao(getString(R.string.rw_proxima)) { runCatching { mc.transportControls.skipToNext() } }
        primeiras += MainActivity.Opcao(getString(R.string.rw_anterior)) { runCatching { mc.transportControls.skipToPrevious() } }
    }
    val ultimas = mutableListOf<MainActivity.Opcao>()
    // Controle parental (bloco 7): travar pede o PIN (senão uma criança destrava); destravar também
    val travado = CardMenu.isLocked(this, pacote)
    ultimas += MainActivity.Opcao(getString(if (travado) R.string.rw_destravar else R.string.rw_travar)) {
        PinNaTela.pedir(this, getString(if (travado) R.string.rw_destravar else R.string.rw_travar)) {
            CardMenu.setLocked(this, pacote, !travado)
            // A trava de fora da home (busca, Google, outro launcher) depende do serviço de acessibilidade. Sem ele, a
            // trava vale só daqui: diz isso em vez de deixar a pessoa achar que o app está trancado (revisor 26/11).
            if (!travado && br.paulo.tvlauncher.AutorizaShizukuService.instancia == null)
                AvisoTv.mostrar(this, getString(R.string.rw_travar), getString(R.string.rw_travar_sem_acesso), 10, som = false,
                    guardarSeApagada = false, historico = false)
        }
    }
    val noBoot = CardMenu.isBootApp(this, pacote)   // a mesma escolha de Ajustes > Ao ligar a TV
    ultimas += MainActivity.Opcao(getString(if (noBoot) R.string.rw_ao_ligar_tirar else R.string.rw_ao_ligar)) {
        CardMenu.setBootApp(this, if (noBoot) null else pacote)
    }
    ultimas += MainActivity.Opcao(getString(R.string.rw_detalhes)) {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pacote")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { cruz?.naoAbriu() }
    }
    return primeiras to ultimas
}

/** Reordenar (como no Projectivy): ◀ ▶ levam o card pela fileira, OK termina. A ordem do mundo vira "Do meu jeito". */
internal fun MainActivity.reordenarNoMundo(pacote: String) {
    val (cat, _) = mundoEmFoco() ?: return
    cruz?.comecarAMover("app:$pacote") { passo ->
        val o = WorldOptions.of(this, cat)
        val atual = cruz?.categoriaAtual()?.itens.orEmpty().map { it.id }.filter { it.startsWith("app:") }.map { it.removePrefix("app:") }
        if (pacote !in atual) return@comecarAMover
        WorldOptions.save(this, cat, o.copy(sort = WorldOptions.Sort.MANUAL, manual = WorldOptions.Rules.move(atual, pacote, passo)))
        atualizarAposMudanca("app:$pacote")
    }
}
