package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.setTextIfChanged
import br.paulo.tvlauncher.resources.R
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import br.paulo.tvlauncher.input.SpeechTap
import br.paulo.tvlauncher.player.AberturaProntaTv
import br.paulo.tvlauncher.player.AberturaSerie
import br.paulo.tvlauncher.player.Capitulos
import br.paulo.tvlauncher.player.EpisodeSegments
import br.paulo.tvlauncher.player.Idioma
import br.paulo.tvlauncher.player.JuntoRegras
import br.paulo.tvlauncher.player.LegendaBaixar
import br.paulo.tvlauncher.player.PlayerImagem
import br.paulo.tvlauncher.player.PlaybackFailure
import br.paulo.tvlauncher.player.SondaMidia
import br.paulo.tvlauncher.player.SubtitleSync
import br.paulo.tvlauncher.player.avisoBreve
import br.paulo.tvlauncher.player.buscaLegenda
import br.paulo.tvlauncher.player.item
import br.paulo.tvlauncher.player.recarregarComLegenda
import br.paulo.tvlauncher.player.rotuloAtraso
import br.paulo.tvlauncher.player.vigiarAbertura
import java.util.Locale
import br.paulo.tvlauncher.observer.MedidasTv
import br.paulo.tvlauncher.observer.Placar
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.VodActivity

/** O vídeo da VodActivity por dentro: sondar o endereço, miniaturas da barra, textura, abertura pronta, assistir junto, legenda, barra, falha e nova tentativa (refatoração G, 03/12/2026). Só mudou de arquivo: são extensões da VodActivity, no mesmo pacote. */

/**
 * Elevação 6.3: a abertura deste episódio marcada pela comunidade (IntroDB). Chega depois do vídeo começar (o
 * pedido nunca atrasa o play) e vale antes da marcação manual da série, que é uma só para todos os episódios e
 * fica de reserva. Se a pessoa marcou à mão enquanto o pedido ia, vale o que ela marcou.
 */
internal fun VodActivity.buscarAberturaPronta(manual: AberturaSerie.Marca?) {
    if (!serie) return
    val b = runCatching { buscaLegenda() }.getOrNull() ?: return
    val tmdb = b.tmdb ?: return
    if (!b.eEpisodio) return
    Fundo.rodar("abertura-pronta") {
        val t = runCatching { AberturaProntaTv.buscar(this, tmdb, b.temporada!!, b.episodio!!) }.getOrNull() ?: return@rodar
        tela.post {
            if (isDestroyed) return@post
            t.resumo?.let { resumo = it }
            t.creditos?.let { creditosBanco = it }
            // a pessoa marcou a abertura enquanto isso: vale a dela
            if (t.abertura != null && (abertura === manual || aberturaDoArquivo)) { abertura = t.abertura; aberturaDoArquivo = false }
            vigiarAbertura()
        }
    }
}

/** Abre o arquivo à parte (SondaMidia): capítulos, fontes anexadas do MKV e, depois, as miniaturas. */
internal fun VodActivity.sondar(u: String, dados: androidx.media3.datasource.DataSource.Factory) {
    sonda?.fechar()
    sondaUrl = u; capitulos = emptyList()
    val s = SondaMidia(android.net.Uri.parse(u), dados)
    sonda = s
    s.abrir { caps, fontes, vl, va ->
        fontes.forEach { (nome, bytes) -> assAjustes.fonte(nome, bytes) }
        tela.post {
            if (isDestroyed || sonda !== s) return@post
            capitulos = caps
            tamMiniatura = Capitulos.tamanhoMiniatura(vl, va)
            miniatura.layoutParams = (miniatura.layoutParams as FrameLayout.LayoutParams).apply {
                width = dp(tamMiniatura.first); height = dp(tamMiniatura.second)
            }
            // Ideia 5: sem abertura marcada na série, vale o capítulo "Opening"/"Abertura" do próprio arquivo.
            if (abertura == null) Capitulos.abertura(caps)?.let { c ->
                val m = AberturaSerie.Marca(c.inicioMs, c.fimMs)
                if (AberturaSerie.valida(m)) { abertura = m; aberturaDoArquivo = true }
            }
            if (resumo == null) resumo = EpisodeSegments.resumoDoCapitulo(caps)
            vigiarAbertura()
        }
    }
}

/** Pede a miniatura do ponto escolhido com ◀ ▶ segurados (no máximo uma a cada 2 s de vídeo). */
internal fun VodActivity.pedirMiniatura(alvo: Long, dur: Long) {
    val s = sonda ?: return
    if (alvo < 0 || dur <= 0) { miniatura.visibility = View.GONE; return }
    val larguraBarra = progresso.width.takeIf { it > 0 } ?: return
    val pai = miniatura.parent as? View ?: return
    val noPai = IntArray(2).also { pai.getLocationInWindow(it) }[0]
    val esqProgresso = IntArray(2).also { progresso.getLocationInWindow(it) }[0] - noPai
    val esqBarra = IntArray(2).also { barra.getLocationInWindow(it) }[0] - noPai
    val x = br.paulo.tvlauncher.player.PlayerSeekThumb.left(esqProgresso, larguraBarra, alvo, dur, dp(tamMiniatura.first), esqBarra, barra.width,
        progresso.layoutDirection == View.LAYOUT_DIRECTION_RTL)
    // Com START, a miniatura parada fica na borda esquerda (LTR) ou encostada na direita (RTL).
    val parada = if (pai.layoutDirection == View.LAYOUT_DIRECTION_RTL) pai.width - dp(tamMiniatura.first) else 0
    miniatura.translationX = (x - parada).toFloat()
    if (kotlin.math.abs(alvo - miniaturaPedida) < 2_000) return
    miniaturaPedida = alvo
    val (l, a) = tamMiniatura
    s.miniatura(alvo, l, a) { _, bmp ->
        tela.post {
            if (isDestroyed || avanco.alvo < 0) return@post
            miniatura.setImageBitmap(bmp); miniatura.visibility = View.VISIBLE
        }
    }
}

internal fun VodActivity.usarTextura() {
    if (textura != null) return
    player?.let { if (tunel.on) tunel.turnOff(it, reloadNow = it.playerError != null) }   // túnel só desenha numa SurfaceView
    val raiz = video.parent as? FrameLayout ?: return
    val t = android.view.TextureView(this)
    raiz.addView(t, raiz.indexOfChild(video), FrameLayout.LayoutParams(video.layoutParams as FrameLayout.LayoutParams))
    t.addOnLayoutChangeListener(mudouArea)
    textura = t
    player?.setVideoTextureView(t)
    video.visibility = View.GONE
    tamanhoVideo?.let { v -> PlayerImagem.aplicar(t, modoImagem, v.width, v.height, v.pixelWidthHeightRatio) }
}

/**
 * "O que ele disse?" (proposta C, etapa 1, 20/11/2026): volta 10 s e, se a legenda estava desligada, liga a do idioma
 * da TV (senão a primeira) só até o ponto em que estava; depois volta como era. Com legenda já ligada, só volta.
 */
internal fun VodActivity.repetirFala() {
    val p = player ?: return
    val agora = p.currentPosition
    val comLegenda = legendaArquivo != null || p.currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
    p.seekTo(EpisodeSegments.repetirDe(agora))
    mostrarBarra()
    if (comLegenda) return
    val grupos = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
    val escolha = grupos.flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) }.map { g to it } }
        .let { l -> l.firstOrNull { (g, i) -> Idioma.normalizar(g.getTrackFormat(i).language) == idiomaTv } ?: l.firstOrNull() }
    if (escolha == null) { avisoBreve(getString(R.string.seg_sem_legenda)); return }
    if (paramsAntesRepetir == null) paramsAntesRepetir = p.trackSelectionParameters
    repetindoAte = maxOf(repetindoAte, agora)
    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        .setOverrideForType(TrackSelectionOverride(escolha.first.mediaTrackGroup, escolha.second)).build()
    tela.removeCallbacks(vigiaRepetir); tela.postDelayed(vigiaRepetir, 500)
}

/** Liga a ponte com a outra TV: a chave diz o que toca aqui; pausa e pulos de lá chegam pelo [JuntoNoPlayer.aplicar]. */
internal fun VodActivity.ligarJunto(direto: String?) {
    val b = buscaLegenda()
    junto = JuntoNoPlayer(this, aplicar = { tocando, alvo ->
        player?.let { p -> if (alvo != null) p.seekTo(alvo); p.playWhenReady = tocando; mostrarBarra() }
    }, posicao = { player?.currentPosition ?: 0L }, tocandoAgora = { player?.isPlaying == true }).also {
        it.tocandoTitulo(JuntoRegras.chaveVod(b.tmdb, b.temporada, b.episodio, direto ?: intent.getStringExtra(VodActivity.EXTRA_TITULO)))
        it.ligar()
    }
}

internal fun VodActivity.atualizarBarra() {
    val p = player ?: return
    val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }
    val pos = avanco.alvo.takeIf { it >= 0 } ?: p.currentPosition   // segurando ◀ ▶: mostra para onde vai
    // Pausado: o selo da TV ao vivo ("⏸ PAUSADO · OK continua"), à direita, em vez do ⏸ solto no começo do tempo.
    val pausado = !p.isPlaying && p.playbackState == Player.STATE_READY
    estadoBarra.visibility = if (pausado) View.VISIBLE else View.GONE
    if (pausado) estadoBarra.setTextIfChanged(getString(R.string.pausa_selo))
    // "termina às 22:40" (como Plex e Apple TV; proposta C, etapa 1): na velocidade atual, no formato 12/24 h da TV.
    val fim = dur?.let { EpisodeSegments.terminaEm(System.currentTimeMillis(), pos, it, p.playbackParameters.speed) }
    val termina = fim?.let { "   ·   " + getString(R.string.seg_termina, android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(it))) }.orEmpty()
    // Só troca o que mudou: pausado com a barra fixa, o tique de 1 s reescrevia o mesmo texto e a tela redesenhava à toa
    // (TextIfChanged, 03/12/2026).
    tempo.setTextIfChanged((dur?.let { "${relogio(pos)} / ${relogio(it)}   −${relogio(it - pos)}" } ?: relogio(pos)) + termina)
    progresso.progress = dur?.let { (pos * 1000 / it).toInt() } ?: 0
    progresso.secondaryProgress = dur?.let { (p.bufferedPosition * 1000 / it).toInt() } ?: 0
}

/**
 * A cada 5 s: liga o ouvido ([SpeechTap]) só com legenda baixada; confere o relógio dele contra o do player; e a cada
 * minuto tenta o acerto ([SubtitleSync]). Com encaixe seguro, refaz a legenda no novo atraso e avisa.
 */
internal fun VodActivity.vigiarLegenda() {
    val p = player ?: return
    val arq = legendaArquivo
    SpeechTap.ligado = arq != null && !atrasoManual && acertosAuto < 2
    if (!SpeechTap.ligado || !p.isPlaying) return
    SpeechTap.relogioMs()?.let { r -> if (r - p.currentPosition !in -500L..5_000L) SpeechTap.invalidar() }
    if (++tiquesLegenda % 12 != 0 || acertando || arq == null) return
    acertando = true
    val k = chave; val atual = atrasoLegenda
    Fundo.rodar("legenda-acerta") {
        val r = runCatching {
            val (inicio, e) = SpeechTap.trecho(SubtitleSync.JANELA_ANALISE_MS) ?: return@runCatching null
            SubtitleSync.ajustar(SubtitleSync.marcarFala(e), inicio, SubtitleSync.falasDoSrt(arq.readText()))
        }.getOrNull()
        val total = atual + (r?.atrasoMs ?: 0L)
        val f = if (SubtitleSync.aplicar(r)) LegendaBaixar.ajustar(this, k, total) else null
        if (f != null) VodSettings.setSubtitleDelay(this, k, total)
        tela.post {
            acertando = false
            if (isDestroyed || atrasoManual || legendaArquivo?.path != arq.path || atrasoLegenda != atual) return@post
            if (r != null) android.util.Log.i("TvLauncher.Legenda", " ajuste ${r.atrasoMs} ms, confiança ${"%.1f".format(Locale.ROOT, r.confianca)}")
            if (r != null && !SubtitleSync.aplicar(r)) { acertosAuto = 2; return@post }   // já está no lugar: para de escutar
            if (f == null) return@post
            acertosAuto++
            legendaArquivo = f; atrasoLegenda = total
            avisoBreve(getString(R.string.legenda_acertada, rotuloAtraso(total)))
            recarregarComLegenda()
        }
    }
}

/**
 * Parou de tentar: some a cortina, o "Carregando" e a barra com "0:00" (ela só se esconde sozinha tocando), e entra
 * a caixa com o que houve e a causa. O foco começa em "Sair" (o seguro, à esquerda, como toda CaixaTv); VOLTAR na
 * caixa também sai. "Tentar de novo" pede o vídeo outra vez do mesmo ponto, com as tentativas zeradas.
 */
internal fun VodActivity.falhou(k: PlaybackFailure.Kind) {
    tirarCortina(); esconderAviso()
    tela.removeCallbacks(tique); tela.removeCallbacks(esconderBarra)
    barra.visibility = View.GONE; posicionarLegenda()
    if (isFinishing || isDestroyed || !visivel) return
    caixaFalha?.let { caixaFalha = null; runCatching { it.dismiss() } }
    val (frase, causa) = textosFalha(k)
    caixaFalha = CaixaTv(this).setTitle(frase).setMessage(causa)
        .setNegativeButton(R.string.home_sair) { _, _ -> caixaFalha = null; finish() }
        .setPositiveButton(R.string.tentar_de_novo) { _, _ -> caixaFalha = null; tentarDeNovo() }
        .setOnCancelListener { caixaFalha = null; finish() }
        .show()
}

/**
 * A frase e a causa de cada falha (os nomes seguem PlaybackFailure.messageKey; o PlaybackFailureTest confere as
 * línguas). Fonte do próprio dono ([fonteLocal]): as versões _local, sem provedor nem conta vencida.
 */
internal fun VodActivity.textosFalha(k: PlaybackFailure.Kind): Pair<String, String> = when (k) {
    PlaybackFailure.Kind.GONE -> if (fonteLocal) R.string.vod_fail_gone_title_local to R.string.vod_fail_gone_cause_local
        else R.string.vod_fail_gone_title to R.string.vod_fail_gone_cause
    PlaybackFailure.Kind.REFUSED -> R.string.vod_fail_refused_title to
        if (fonteLocal) R.string.vod_fail_refused_cause_local else R.string.vod_fail_refused_cause
    PlaybackFailure.Kind.SERVER -> R.string.vod_fail_server_title to
        if (fonteLocal) R.string.vod_fail_server_cause_local else R.string.vod_fail_server_cause
    PlaybackFailure.Kind.NETWORK -> R.string.vod_fail_network_title to
        if (fonteLocal) R.string.vod_fail_network_cause_local else R.string.vod_fail_network_cause
    PlaybackFailure.Kind.UNPLAYABLE -> R.string.vod_fail_unplayable_title to R.string.vod_fail_unplayable_cause
}.let { (a, b) -> getString(a) to getString(b) }

internal fun VodActivity.tentarDeNovo() {
    val p = player ?: return
    val u = url ?: return
    tentativas = 0
    mostrarAviso(getString(R.string.vod_carregando))
    val pos = p.currentPosition
    SpeechTap.proximaPosicao(pos)
    p.setMediaItem(item(u), pos)
    p.prepare()
    p.playWhenReady = true
}

// ---------------------------------------------------------------- barra de baixo (era do VodActivity.kt)

/**
 * A legenda fica a 56 dp do fundo; a barra ocupa ~130 dp. Sem isto, com a barra na tela (pausa, ◀ ▶) a fala ficava
 * por cima da barra (o comentário do onCreate prometia "acima da barra", mas nada a subia).
 */
internal fun VodActivity.posicionarLegenda() {
    if (!legendaPronta) return
    if (barra.visibility != View.VISIBLE) { legenda.translationY = 0f; return }
    barra.post {
        if (barra.visibility != View.VISIBLE) return@post
        // topo da barra (altura + margem de 26 dp) mais uma folga de 12 dp, menos onde a legenda já está (56 dp)
        legenda.translationY = -(barra.height + dp(26) + dp(12) - dp(56)).coerceAtLeast(0).toFloat()
    }
}

internal fun VodActivity.mostrarBarra(fixa: Boolean = false) {
    barra.visibility = View.VISIBLE
    posicionarLegenda()
    atualizarBarra()
    tela.removeCallbacks(tique); tela.postDelayed(tique, 1_000)
    tela.removeCallbacks(esconderBarra)
    if (!fixa) tela.postDelayed(esconderBarra, VodActivity.ESCONDER_MS)
}

/** Fecha o trecho medido (a tela saiu da frente ou o vídeo acabou) e grava as taxas, se tocou o bastante. */
internal fun VodActivity.medirTrecho() {
    val r = medida.fechar(android.os.SystemClock.elapsedRealtime(), perdidos - perdidosMedidos)
    perdidosMedidos = perdidos
    r ?: return
    MedidasTv.anotar(this, Placar.Chave.VOD_TRAVADAS, r.travadasPorHora)
    MedidasTv.anotar(this, Placar.Chave.VOD_PERDIDOS, r.perdidosPorMin)
}

internal fun VodActivity.relogio(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}
