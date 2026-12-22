package br.paulo.tvlauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.os.Process
import android.os.SystemClock
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.util.Log
import br.paulo.tvlauncher.listen.OuvirEstado
import br.paulo.tvlauncher.listen.SleepNoise
import br.paulo.tvlauncher.resources.R

// Do OuvirServico, sem mudar nada (refatoração G, fase 5): o volume e o foco de áudio do ruído para dormir, a sessão de
// mídia (teclas do controle) e a notificação do serviço em primeiro plano. O estado continua no serviço.

internal fun OuvirServico.nomeRuido(c: SleepNoise.Cor) = getString(when (c) {
    SleepNoise.Cor.BRANCO -> R.string.sn_white
    SleepNoise.Cor.ROSA -> R.string.sn_pink
    SleepNoise.Cor.MARROM -> R.string.sn_brown
})

/**
 * Volume de partida ([SleepNoise.volumeInicial]): desce até o teto da noite que já vale na casa (hora de dormir das
 * crianças ou o teto da noite, HoraDormirTv.tetoAgora); sem teto (de dia) não mexe. Nunca sobe; no fim volta ([devolverVolume]). VOLUME + segue pelo mesmo
 * HoraDormirTv.tecla de sempre.
 */
internal fun OuvirServico.baixarVolumeParaDormir() {
    runCatching {
        val am = getSystemService(android.media.AudioManager::class.java) ?: return
        val atual = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        val novo = SleepNoise.volumeInicial(atual, max, br.paulo.tvlauncher.alarm.HoraDormirTv.tetoAgora(this))
        if (novo < atual) {
            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, novo, 0)
            // Guarda para devolver no fim (revisão do #809: a TV ficava mais baixa sem explicação).
            if (volumeAntesRuido < 0) volumeAntesRuido = atual
            volumePostoRuido = novo
        }
    }
}

/**
 * O ruído acabou, parou ou foi trocado: devolve o volume de antes ([SleepNoise.volumeDeVolta]), só se ninguém mexeu
 * no volume enquanto tocava, e nunca dentro da noite da casa (de madrugada a TV não sobe sozinha).
 */
internal fun OuvirServico.devolverVolume() {
    val antes = volumeAntesRuido; val posto = volumePostoRuido
    // Esquece sempre: guardar para "devolver de dia" fazia o volume subir sozinho de manhã, no meio de uma rádio
    // (o serviço continua vivo); de noite o volume baixo fica, como a hora de dormir manda.
    volumeAntesRuido = -1; volumePostoRuido = -1
    if (antes < 0) return
    runCatching {
        val am = getSystemService(android.media.AudioManager::class.java) ?: return
        val atual = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        val noite = br.paulo.tvlauncher.alarm.HoraDormirTv.tetoAgora(this) != null
        SleepNoise.volumeDeVolta(antes, posto, atual, noite)?.let { am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, it, 0) }
    }
}

internal fun OuvirServico.pedirFocoRuido(): Boolean {
    val am = getSystemService(android.media.AudioManager::class.java) ?: return true
    val pedido = focoRuido ?: android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setWillPauseWhenDucked(false)   // abaixar não importa: o ruído já é baixo
        .setOnAudioFocusChangeListener(mudouFocoRuido, ui).build().also { focoRuido = it }
    return runCatching { am.requestAudioFocus(pedido) != android.media.AudioManager.AUDIOFOCUS_REQUEST_FAILED }.getOrDefault(true)
}

internal fun OuvirServico.soltarRuido() {
    // O timer do ruído é dele (sem o Runnable dormir): não passa para o podcast ou a rádio que vier depois.
    if (ruidoPlayer != null) { dormirAte = 0L; ui.removeCallbacks(tiqueRuido) }
    devolverVolume()   // também quando o ruído nem chegou a tocar (falha no comecar)
    ruidoPlayer?.soltar(); ruidoPlayer = null; pausaDoFoco = false
    focoRuido?.let { f -> runCatching { getSystemService(android.media.AudioManager::class.java)?.abandonAudioFocusRequest(f) } }
    focoRuido = null
}

internal fun OuvirServico.estadoSessao(estado: Int): PlaybackState {
    val ep = episodio != null
    val acoes = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
        (if (ep) PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND else 0L) or
        (if (ep && capitulos.isNotEmpty()) PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS else 0L)
    val vel = if (estado == PlaybackState.STATE_PLAYING) (if (ep) player?.playbackParameters?.speed ?: 1f else 1f) else 0f
    return PlaybackState.Builder().setActions(acoes)
        .setState(estado, if (ep) posicaoMs else PlaybackState.PLAYBACK_POSITION_UNKNOWN, vel).build()
}

/** A sessão que recebe as teclas de mídia de qualquer tela. Uma por serviço; reativada a cada rádio nova. */
internal fun OuvirServico.garantirSessao() {
    val s = sessao ?: MediaSession(this, "SofalyOuvir").also { nova ->
        nova.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = continuar()
            // ⏯ enquanto carrega: o padrão só vê "tocando" no STATE_PLAYING e chamava onPlay (nada). Aqui vale o pedido.
            override fun onMediaButtonEvent(i: Intent): Boolean {
                @Suppress("DEPRECATION") val k = i.getParcelableExtra<android.view.KeyEvent>(Intent.EXTRA_KEY_EVENT)
                if (k != null && (k.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || k.keyCode == android.view.KeyEvent.KEYCODE_HEADSETHOOK)) {
                    if (k.action == android.view.KeyEvent.ACTION_DOWN && k.repeatCount == 0) alternar()
                    return true
                }
                return super.onMediaButtonEvent(i)
            }
            override fun onPause() = pausar()
            override fun onStop() = parar()
            // Teclas ⏪ ⏩ do controle (podcast): 15 s para trás, 30 s para frente.
            override fun onFastForward() = pular(OuvirServico.AVANCAR_MS)
            override fun onRewind() = pular(-OuvirServico.VOLTAR_MS)
            override fun onSeekTo(pos: Long) = irPara(pos)
            // ⏭ ⏮ (controles que têm): próximo capítulo / começo do capítulo.
            override fun onSkipToNext() = irCapitulo(1)
            override fun onSkipToPrevious() = irCapitulo(-1)
        }, ui)
        sessao = nova
    }
    runCatching {
        // A tela pelo nome (TvScreens): o mesmo componente de antes, sem o serviço enxergar as telas do :app.
        s.setSessionActivity(PendingIntent.getActivity(this, 0, TvScreens.intent(this, if (episodio != null) TvScreens.PODCASTS else TvScreens.RADIO)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        s.isActive = true
    }
}

// ---------------------------------------------------------------- notificação (exigida pelo serviço em primeiro plano)

internal fun OuvirServico.primeiroPlano(titulo: String, texto: String) {
    val nm = getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 26 && nm?.getNotificationChannel(OuvirServico.CANAL) == null)
        nm?.createNotificationChannel(NotificationChannel(OuvirServico.CANAL, getString(R.string.ouv_canal), NotificationManager.IMPORTANCE_LOW))
    fun acao(o: String, cod: Int) = PendingIntent.getBroadcast(this, cod,
        Intent(this, OuvirComandoReceiver::class.java).setAction(OuvirEstado.ACAO_COMANDO).putExtra(OuvirEstado.EXTRA_O, o),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, OuvirServico.CANAL) else @Suppress("DEPRECATION") Notification.Builder(this)
    b.setSmallIcon(R.drawable.ic_ouvir).setContentTitle(titulo.ifEmpty { getString(R.string.ra_coluna) }).setOngoing(true)
        .setContentText(texto.ifEmpty { null })
        .addAction(Notification.Action.Builder(null, getString(if (pausado) R.string.ra_continuar else R.string.ra_pausar), acao(OuvirEstado.ALTERNAR, 1)).build())
        .addAction(Notification.Action.Builder(null, getString(R.string.ra_parar), acao(OuvirEstado.PARAR, 2)).build())
    sessao?.let { b.setStyle(Notification.MediaStyle().setMediaSession(it.sessionToken).setShowActionsInCompactView(0, 1)) }
    val n = b.build()
    try {
        if (!emPrimeiroPlano) {
            if (Build.VERSION.SDK_INT >= 29) startForeground(OuvirServico.NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(OuvirServico.NOTIF_ID, n)
            emPrimeiroPlano = true
        } else nm?.notify(OuvirServico.NOTIF_ID, n)
    } catch (e: Exception) {
        Log.w(OuvirServico.TAG, "primeiro plano: ${e.safeSummary()}")
        // Sem primeiro plano o Android derruba o processo depois (ForegroundServiceDidNotStartInTime): sai antes.
        if (!emPrimeiroPlano) { soltarPlayer(); radio = null; episodio = null; ruido = null; stopSelf() }
    }
}

// ---------------------------------------------------------------- estado para fora

internal fun OuvirServico.publicar() {
    ruido?.let { publicarRuido(it); return }
    val r = radio; val e = episodio
    if (r == null && e == null) return
    val agora = tocando
    // Para fora vai o PEDIDO (tocar/pausado), não o som: reconectando, a pílula mostra "tocando" e o OK pausa, como esperado.
    val pedido = player?.playWhenReady == true
    val (tipo, id, titulo, detalhe) = if (r != null) listOf("radio", r.id, r.nome, musica)
        else listOf("podcast", e!!.feed + "\u0001" + e.ep.guid, e.podcast, e.ep.titulo)
    OuvirEstado.gravar(this, OuvirEstado.Estado(tipo, id, titulo, detalhe, pedido, Process.myPid(), SystemClock.elapsedRealtime()))
    sessao?.let { s ->
        runCatching {
            s.setPlaybackState(estadoSessao(when {
                agora -> PlaybackState.STATE_PLAYING
                pedido -> PlaybackState.STATE_BUFFERING
                else -> PlaybackState.STATE_PAUSED
            }))
            s.setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, if (r != null) musica.ifEmpty { r.nome } else e!!.ep.titulo)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, if (r != null) (if (musica.isEmpty()) getString(R.string.ra_coluna) else r.nome) else e!!.podcast)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, if (r != null) -1L else duracaoMs)   // -1 = ao vivo
                .build())
        }
    }
    primeiroPlano(titulo, detalhe)
    avisar()
}

/** O ruído para fora: tipo "ruido", o nome da cor e quanto falta ("Fades out in 25 min"). */
internal fun OuvirServico.publicarRuido(c: SleepNoise.Cor) {
    val pedido = ruidoPlayer?.pausado == false
    val nome = nomeRuido(c)
    val falta = SleepNoise.minutosRestantes(dormirAte, SystemClock.elapsedRealtime())
    val detalhe = if (falta > 0) getString(R.string.sn_ends_in, falta) else ""
    OuvirEstado.gravar(this, OuvirEstado.Estado("ruido", c.name, nome, detalhe, pedido, Process.myPid(), SystemClock.elapsedRealtime(), dormirAte))
    sessao?.let { s ->
        runCatching {
            s.setPlaybackState(estadoSessao(if (pedido) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED))
            s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, nome)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, getString(R.string.sn_shelf))
                .putLong(MediaMetadata.METADATA_KEY_DURATION, -1L).build())
        }
    }
    primeiroPlano(nome, detalhe)
    avisar()
    ui.removeCallbacks(tiqueRuido)
    if (falta > 0) ui.postDelayed(tiqueRuido, 60_000L)
}

internal fun OuvirServico.avisar() = OuvirServico.ouvintes.forEach { f -> ui.post { runCatching { f() } } }
