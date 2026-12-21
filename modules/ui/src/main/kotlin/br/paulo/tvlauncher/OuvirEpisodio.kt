package br.paulo.tvlauncher

import android.util.Log
import androidx.media3.common.C
import br.paulo.tvlauncher.OuvirServico.Companion.RETOMAR
import br.paulo.tvlauncher.OuvirServico.Companion.SALVAR_MS
import br.paulo.tvlauncher.OuvirServico.Companion.TAG
import br.paulo.tvlauncher.OuvirServico.Companion.efetivo
import br.paulo.tvlauncher.OuvirServico.Companion.fila
import br.paulo.tvlauncher.OuvirServico.EpisodioTocando
import br.paulo.tvlauncher.listen.AjustesPodcast
import br.paulo.tvlauncher.listen.EpisodeText
import br.paulo.tvlauncher.listen.Podcasts
import br.paulo.tvlauncher.resources.R

// O episódio de podcast no Ouvir: pedir para tocar, começar no player, gravar a posição e decidir o fim.
// Saiu de OuvirServico.kt (fase 5 da Refatoração G), sem mudar o que faz.

/**
 * Toca o episódio [e] a partir de [inicioMs] ([RETOMAR] = de onde parou). O mesmo episódio já carregado continua
 * (e vai para [inicioMs], se veio um). Antes de tocar, fora da thread da tela:
 *  - o endereço do áudio vem do feed (de fora): apontando para a própria TV ou a rede da casa, não toca;
 *  - a posição é lida na fila dos podcasts, DEPOIS da gravação de onde o anterior parou (a ordem é garantida).
 */
internal fun OuvirServico.tocarEp(e: EpisodioTocando, inicioMs: Long, daFila: Boolean = false) {
    if (!daFila) fila = emptyList()
    val atual = episodio
    if (atual != null && atual.feed == e.feed && atual.ep.guid == e.ep.guid && player != null) {
        if (inicioMs >= 0) player?.seekTo(inicioMs)
        continuar(); return
    }
    val n = ++pedidoEp
    largarAtual()
    val app = applicationContext
    Fundo.rodar("podcast") {
        val proibido = EpisodeText.blockedTarget(e.ep.url)
        Podcasts.naFila {
            val inicio = if (inicioMs >= 0) inicioMs else Podcasts.retomarEm(Podcasts.posicoes(app)[Podcasts.chave(e.feed, e.ep.guid)])
            ui.post {
                if (n != pedidoEp) return@post   // outro pedido chegou depois
                if (proibido) {
                    Log.w(TAG, "endereço do episódio aponta para a própria rede: não toquei")
                    TvNotice.quick(this, e.ep.titulo, getString(R.string.pod_falhou), 6); parar()
                } else comecarEp(e, inicio)
            }
        }
    }
}

internal fun OuvirServico.comecarEp(e: EpisodioTocando, inicioMs: Long) {
    episodio = e
    if (e.ep.video) Log.w(TAG, "episódio em vídeo tocado só como áudio: ${e.ep.titulo}")   // a tela abre o vídeo no player
    val ef = efetivo(this, e.feed)
    player = novoPlayer(e.ep.url, fala = true).also { p ->
        p.setPlaybackSpeed(ef.velocidade)
        p.skipSilenceEnabled = ef.pularSilencio
        // Começando do zero, pula a abertura que o dono marcou para este podcast.
        val inicio = AjustesPodcast.inicio(inicioMs, ef.aberturaS, e.ep.duracaoS * 1000L)
        if (inicio > 0) p.seekTo(inicio)
        p.prepare(); p.playWhenReady = true
    }
    aplicarEfeito()
    ui.removeCallbacks(salvarPeriodico); ui.postDelayed(salvarPeriodico, SALVAR_MS)
    ui.removeCallbacks(vigiaFim); ui.postDelayed(vigiaFim, 1_000)
    carregarCapitulos(e)
    carregarTexto(e)
    garantirSessao()
    primeiroPlano(e.podcast, e.ep.titulo)
    publicar()
}

/** Grava onde o episódio está (fora da thread da tela: é disco). */
internal fun OuvirServico.salvarPosicao(fim: Boolean = false) {
    val e = episodio ?: return
    val dur = duracaoMs
    val ms = if (fim) maxOf(dur, posicaoMs) else posicaoMs
    val p = Podcasts.Posicao(e.feed, e.ep.guid, ms, dur, fim, System.currentTimeMillis(), e.ep.titulo, e.podcast)
    val app = applicationContext
    Podcasts.naFila { Podcasts.guardarPosicao(app, p) }
}

/** [pulouFim]: chegou ao trecho do fim que o dono mandou pular ([vigiaFim]); é fim, mesmo antes dos 95%. */
internal fun OuvirServico.terminouEpisodio(pulouFim: Boolean = false) {
    if (episodio == null) return
    // Conexão que cai sem erro (áudio sem tamanho declarado) também chega aqui: antes de 95% da duração conhecida
    // não é fim, é queda. Guarda onde parou (o parar grava) e avisa; não marca como ouvido.
    val dur = duracaoMs; val pos = posicaoMs
    // Só com a duração que o PLAYER sabe: a do feed (itunes:duration) costuma vir inflada pela propaganda dinâmica,
    // e um fim de verdade virava "falhou" e nunca marcava ouvido.
    val durDoPlayer = player?.duration?.let { it != C.TIME_UNSET && it > 0 } == true
    if (!Podcasts.fimDeVerdade(pos, dur, durDoPlayer, pulouFim)) {
        Log.w(TAG, "fim antes da hora ($pos de $dur ms): guardei a posição")
        TvNotice.quick(this, episodio?.ep?.titulo.orEmpty(), getString(R.string.pod_falhou), 6)
        parar(); return
    }
    salvarPosicao(fim = true)
    episodio = null   // já gravado como ouvido: o parar() não grava de novo no meio
    // Meu jornal: acabou um, vem o próximo da fila (do começo).
    fila.firstOrNull()?.let { prox -> fila = fila.drop(1); tocarEp(prox, 0L, daFila = true); return }
    parar()
}
