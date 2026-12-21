package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.FfNativo
import br.paulo.tvlauncher.Gatilhos
import br.paulo.tvlauncher.VodActivity
import br.paulo.tvlauncher.input.EfeitosSom
import br.paulo.tvlauncher.input.SpeechTap
import br.paulo.tvlauncher.observer.MedidasTv
import br.paulo.tvlauncher.observer.Placar
import br.paulo.tvlauncher.resources.R
import android.view.View
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup

// Os ouvintes do player do VOD (eventos do ExoPlayer, quadro técnico da ideia 8), tirados do VodActivity.kt
// sem mudar nada do que fazem: cada um é criado uma vez, no mesmo campo da tela de antes.

internal fun VodActivity.analiseDoPlayer(): androidx.media3.exoplayer.analytics.AnalyticsListener = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
    override fun onVideoDecoderInitialized(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, nome: String, inicio: Long, duracao: Long) { decodVideo = nome }
    override fun onAudioDecoderInitialized(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, nome: String, inicio: Long, duracao: Long) { decodAudio = nome }
    override fun onDroppedVideoFrames(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, n: Int, ms: Long) { perdidos += n }
    override fun onVideoInputFormatChanged(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, f: androidx.media3.common.Format,
                                           r: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
        if (f.rotationDegrees != 0) usarTextura()
    }
}

internal fun VodActivity.tiqueDoQuadroTecnico(): Runnable = object : Runnable {
    override fun run() {
        val p = player
        if (p == null || !EfeitosSom.ligado(this@tiqueDoQuadroTecnico, InfoTecnica.PREF)) { infoTec.visibility = View.GONE; return }
        val v = p.videoFormat; val a = p.audioFormat
        val e = InfoTecnica.Estado(
            v?.sampleMimeType, v?.codecs, v?.width ?: 0, v?.height ?: 0, v?.frameRate ?: 0f, decodVideo, perdidos,
            a?.sampleMimeType, a?.codecs, a?.channelCount ?: 0, a?.sampleRate ?: 0, decodAudio,
            listOfNotNull(v?.bitrate, a?.bitrate).filter { it > 0 }.sum(),
            (p.bufferedPosition - p.currentPosition).coerceAtLeast(0), FfNativo.versaoFfmpeg,
            EfeitosSom.atrasoMs(this@tiqueDoQuadroTecnico), EfeitosSom.dialogoAlto(this@tiqueDoQuadroTecnico))
        infoTec.text = InfoTecnica.linhas(e, rotulosInfo).joinToString("\n")
        infoTec.visibility = View.VISIBLE
        // A segunda legenda (em cima) desce para não ficar embaixo do quadro (visto na Sala).
        legenda2.translationY = (infoTec.height + dp(12)).toFloat()
        tela.postDelayed(this, 1_000)
    }
}

internal fun VodActivity.ouvinteDoPlayer(): Player.Listener = object : Player.Listener {
    override fun onPositionDiscontinuity(velha: Player.PositionInfo, nova: Player.PositionInfo, motivo: Int) {
        if (motivo == Player.DISCONTINUITY_REASON_SEEK) { medida.pulou(); SpeechTap.proximaPosicao(nova.positionMs); player?.let { junto?.mudou(it.isPlaying || it.playWhenReady, nova.positionMs) } }
    }
    override fun onRenderedFirstFrame() {
        medida.primeiroQuadro(android.os.SystemClock.elapsedRealtime())?.let { MedidasTv.anotar(this@ouvinteDoPlayer, Placar.Chave.VOD, it) }
        tirarCortina()
    }
    override fun onCues(cues: CueGroup) {
        legendaImg.mostrar(cues.cues)
        val t = cues.cues.filter { it.bitmap == null }.mapNotNull { it.text }.joinToString("\n")
        legenda.text = t
        legenda.visibility = if (t.isBlank()) View.GONE else View.VISIBLE
    }
    override fun onPlaybackStateChanged(estado: Int) {
        player?.let { tunel.onState(it, estado) }
        when (estado) {
            Player.STATE_READY -> {
                LiveAnnounce.ready(aviso, getString(R.string.anuncio_pronto))
                esconderAviso()
                medida.pronto()
                tentativas = 0
                jaTocou = true
                if (!avisouInicio) {
                    avisouInicio = true; avisar(FontesMidia.Momento.COMECOU, player?.currentPosition ?: 0)
                    continuarDeFora()
                }
            }
            Player.STATE_BUFFERING -> {
                medida.carregando(player?.playWhenReady == true); if (cortina == null) mostrarAviso(getString(R.string.vod_carregando))
            }
            Player.STATE_ENDED -> terminar(proximoJa = false)
            else -> {}
        }
        atualizarBarra()
    }
    override fun onIsPlayingChanged(tocando: Boolean) {
        medida.tocando(tocando, android.os.SystemClock.elapsedRealtime())
        if (player?.playbackState == Player.STATE_READY) LiveAnnounce.toggle(barra, tocando, getString(R.string.anuncio_pausado), getString(R.string.anuncio_tocando))
        Gatilhos.avisarDoPlayer(this@ouvinteDoPlayer, tocando); atualizarBarra(); if (!tocando) mostrarBarra(fixa = true) else mostrarBarra()
        player?.let { junto?.mudou(tocando, it.currentPosition) }
        // Trakt/Simkl: começou ou voltou a tocar = "vendo agora"; pausou no meio = pausa (o fim é tratado no avisar).
        val p = player ?: return
        if (avisouInicio && p.playbackState == Player.STATE_READY) contarFora(if (tocando) ServicosSync.Momento.COMECOU else ServicosSync.Momento.PAUSOU, p.currentPosition)
    }
    override fun onPlayerError(erro: PlaybackException) {
        // Ideia 20: erro de rede tenta de novo no mesmo ponto (2, 4 e 8 s), como a TV ao vivo. Arquivo que não existe
        // (404/410), erro que não é de rede ou a 3ª tentativa: a caixa com a causa, "Sair" e "Tentar de novo"
        // (PlaybackFailure; antes o 404 insistia uns 30 s e acabava numa linha de texto sem botão, caça 02/12/2026).
        val p = player ?: return
        if (tunel.onError(p, erro.errorCode, erro.errorCodeName)) return   // era o túnel: já seguiu no modo comum
        val http = VodLoadPolicy.httpStatus(erro)
        val decisao = PlaybackFailure.decide(erro.errorCode, http, tentativas + 1, started = jaTocou)
        // Sem o endereço no registro: no Xtream ele leva usuário e senha.
        android.util.Log.w("TvLauncher.Vod", "erro ${erro.errorCodeName} http=$http tocou=$jaTocou tentativa=${tentativas + 1} -> ${decisao.kind}" +
            (if (decisao.fatal) " (para)" else " (de novo em ${decisao.retryInMs} ms)"))
        val espera = decisao.retryInMs
        if (espera == null) { falhou(decisao.kind); return }
        tentativas++
        mostrarAviso(getString(R.string.vod_tentando, tentativas, FimDoVideo.TENTATIVAS))
        val pos = p.currentPosition
        tela.postDelayed({
            if (player !== p || !visivel) return@postDelayed
            SpeechTap.proximaPosicao(pos)
            p.setMediaItem(item(url ?: return@postDelayed), pos)
            p.prepare()
        }, espera)
    }
    override fun onVideoSizeChanged(t: androidx.media3.common.VideoSize) {
        assAjustes.video(t.width, t.height)
        tamanhoVideo = t
        PlayerImagem.aplicar(areaVideo(), modoImagem, t.width, t.height, t.pixelWidthHeightRatio)
    }

    override fun onTracksChanged(faixas: Tracks) {
        // Ideia 86: a taxa de quadros só se sabe quando a faixa de vídeo chega.
        if (!quadrosDecididos) player?.videoFormat?.frameRate?.takeIf { it > 0f }?.let { fps ->
            quadrosDecididos = true
            TaxaQuadros.aplicar(this@ouvinteDoPlayer, fps)
        }
        if (faixas.groups.isNotEmpty()) {
            val soAudio = faixas.groups.none { it.type == C.TRACK_TYPE_VIDEO }
            capaAudio.visibility = if (soAudio) View.VISIBLE else View.GONE
            if (soAudio) tirarCortina()   // música: não vai haver primeiro quadro
        }
        if (legendaDecidida || faixas.groups.none { it.type == C.TRACK_TYPE_AUDIO }) return
        legendaDecidida = true
        val p = player ?: return
        IdiomaPlayer.aplicar(faixas, p.trackSelectionParameters, prefIdioma, idiomaTv, segundoIdioma, prefAcesso)?.let { p.trackSelectionParameters = it }
        aplicarMemoriaSerie(p, faixas)
        talvezLegendaAuto(faixas)
    }
}
