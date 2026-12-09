package br.paulo.tvlauncher

import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import br.paulo.tvlauncher.OuvirServico.Companion.ESPERA_RETENTATIVA_MS
import br.paulo.tvlauncher.OuvirServico.Companion.RETENTATIVAS
import br.paulo.tvlauncher.OuvirServico.Companion.TAG
import br.paulo.tvlauncher.alarm.TocandoAgora
import br.paulo.tvlauncher.listen.Radios
import br.paulo.tvlauncher.player.PlayerEngine
import br.paulo.tvlauncher.resources.R

// O player do Ouvir (rádio e podcast): criar o ExoPlayer com os ouvintes, o título da música e a queda da rádio.
// Saiu de OuvirServico.kt (fase 5 da Refatoração G), sem mudar o que faz.

internal fun OuvirServico.novoPlayer(url: String, fala: Boolean): ExoPlayer {
    val http = PlayerEngine.data(this, userAgent = Http.USER_AGENT)
    val item = PlayerEngine.item(url).build()
    // O motor único (PlayerEngine), com o foco de áudio: pausa quando outro app toca, abaixa quando o Assistente fala.
    return PlayerEngine.build(this, contentType = if (fala) C.AUDIO_CONTENT_TYPE_SPEECH else C.AUDIO_CONTENT_TYPE_MUSIC).also { p ->
        p.addListener(object : Player.Listener {
            override fun onMediaMetadataChanged(m: androidx.media3.common.MediaMetadata) {
                // ICY "StreamTitle" (Artista - Música) chega como título quando o player lê a rádio direto.
                if (gravador == null) novoTitulo(listOfNotNull(m.title?.toString(), m.artist?.toString()))
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) tentativas = 0
                publicar()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) {
                    // Outro app pegou o som de vez: parar (rádio ao vivo pausada não tem para onde voltar; o
                    // episódio grava onde parou). Fora do próprio callback: soltar o player dentro dele é arriscado.
                    Log.i(TAG, "outro app pegou o som: parei"); ui.post { parar() }; return
                }
                ui.removeCallbacks(pausaLonga)
                pausouEm = if (playWhenReady) 0L else SystemClock.elapsedRealtime()
                if (!playWhenReady) { ui.postDelayed(pausaLonga, TocandoAgora.PAUSADA_MAX_MS); if (episodio != null) salvarPosicao() }
                publicar()
            }
            override fun onPlaybackStateChanged(estado: Int) {
                if (estado != Player.STATE_ENDED) return
                // Rádio: o servidor fechou a transmissão sem erro (reiniciou); ao vivo não "acaba", é queda.
                // Episódio: chegou ao fim = ouvido, e para (nada toca sozinho depois).
                if (episodio != null) ui.post { terminouEpisodio() } else caiu(p, "fim da transmissão")
            }
            override fun onPlayerError(error: PlaybackException) = caiu(p, error.errorCodeName)
        })
        p.setMediaSource(DefaultMediaSourceFactory(http).createMediaSource(item))
    }
}

/** Texto de espera não vale (Radios.musicaUtil). Mudou: anota em "Já tocou" e mostra. */
internal fun OuvirServico.novoTitulo(partes: List<String>) {
    val r = radio ?: return
    val t = partes.filter { Radios.musicaUtil(it, r.nome) }.distinct().joinToString(" · ")
    if (t != musica) {
        musica = t
        tocadas[r.id] = Radios.comTocada(tocadas[r.id].orEmpty(), t, System.currentTimeMillis())
        publicar()
    }
}

/** A rádio caiu: com o som pedido, tenta de novo [RETENTATIVAS] vezes; depois avisa e para. Pausada, espera o continuar. */
private fun OuvirServico.caiu(p: ExoPlayer, motivo: String) {
    val nome = radio?.nome ?: episodio?.ep?.titulo ?: return
    Log.w(TAG, "$nome: $motivo (tentativa ${tentativas + 1})")
    // A gravação nem começou (servidor recusa a 2ª forma de pedir, formato estranho): esta rádio toca direto, sem fita.
    val g = gravador
    if (g != null && player === p && g.anel.escrito == 0L && usarFita) {
        Log.w(TAG, "fita não começou: toca direto"); usarFita = false
        pararGravador(); radio?.let { p.setMediaSource(direto(it)) }
    }
    if (!p.playWhenReady) { publicar(); return }   // pausada: continuar() reconecta; não volta a tocar sozinha
    if (tentativas < RETENTATIVAS) {
        tentativas++
        // Rádio: reconecta no "agora". Episódio: o prepare retoma do ponto em que estava.
        ui.postDelayed({ if (player === p && p.playWhenReady) { reconectar(p); p.prepare() } }, ESPERA_RETENTATIVA_MS)
        return
    }
    TvNotice.quick(this, nome, getString(if (radio != null) R.string.ra_falhou else R.string.pod_falhou), 6)
    ui.post { parar() }
}
