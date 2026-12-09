package br.paulo.tvlauncher.player

import android.view.KeyEvent
import android.view.View
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import br.paulo.tvlauncher.VodActivity

/**
 * As teclas do player de filmes e séries (fase 5 da refatoração G, 09/12/2026): o corpo do onKeyDown/onKeyUp do
 * [VodActivity], tal e qual. Devolve true quando a tecla foi usada; false deixa o Android cuidar dela (o super).
 */
internal fun VodActivity.teclaApertada(keyCode: Int, event: KeyEvent): Boolean {
    val p = player
    apertouTecla = true   // ideia 19: alguém está mexendo, então não é hora de perguntar "ainda está assistindo?"
    // Nos créditos, outra tecla que não o OK = quer ver os créditos: a pílula some e não volta neste trecho.
    if (pilulaProximo && keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER && keyCode != KeyEvent.KEYCODE_BACK) {
        proximoDispensado = true; esconderPilula()
    }
    when (keyCode) {
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> {
            // Ideia 24: com a pílula "Pular abertura" na tela, o OK pula a abertura (sem pausar). Fora dela, pausa.
            val ok = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
            if (ok && pilulaPularPronta && pilulaPular.visibility == View.VISIBLE) {
                if (event.repeatCount == 0) {
                    if (pilulaProximo) terminar(proximoJa = true)
                    else if (pularPara >= 0) { p?.seekTo(pularPara); esconderPilula(); mostrarBarra() }
                }
                return true
            }
            if (event.repeatCount == 0) p?.let { if (it.isPlaying) it.pause() else it.play() }
            return true
        }
        KeyEvent.KEYCODE_MEDIA_PLAY -> { p?.play(); return true }
        KeyEvent.KEYCODE_MEDIA_PAUSE -> { p?.pause(); return true }
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> { pular(p, -10_000L, event); return true }
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { pular(p, +30_000L, event); return true }
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_INFO -> { mostrarBarra(); return true }
        KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CAPTIONS -> { if (event.repeatCount == 0) escolherFaixas(); return true }
        KeyEvent.KEYCODE_MEDIA_NEXT -> if (event.repeatCount == 0 && pularCapitulo(true)) return true
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (event.repeatCount == 0) { if (!pularCapitulo(false)) repetirFala(); return true }
    }
    return false
}

/** Toque: pula o passo na hora. Segurado: a barra anda acelerando aos poucos e o vídeo pula ao soltar (AvancoSegurado). */
private fun VodActivity.pular(p: ExoPlayer?, passo: Long, event: KeyEvent) {
    p ?: return
    val dur = p.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
    val ir = avanco.apertou(p.currentPosition, dur, passo, event.repeatCount, event.eventTime, event.downTime)
    if (ir >= 0) p.seekTo(ir)
    mostrarBarra()
    pedirMiniatura(avanco.alvo, p.duration.takeIf { it != C.TIME_UNSET } ?: 0L)
}

internal fun VodActivity.teclaSolta(keyCode: Int): Boolean {
    when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
            val ir = avanco.soltou()
            esconderMiniatura()
            if (ir >= 0) { player?.seekTo(ir); mostrarBarra() }
            return true
        }
    }
    return false
}

/** ⏭ ⏮ do controle: próximo capítulo / começo deste (ou o anterior, se acabou de começar). */
private fun VodActivity.pularCapitulo(proximo: Boolean): Boolean {
    val p = player ?: return false
    if (capitulos.size < 2) return false
    val ir = if (proximo) Capitulos.proximo(capitulos, p.currentPosition) else Capitulos.anterior(capitulos, p.currentPosition)
    if (ir < 0) return true
    p.seekTo(ir); mostrarBarra()
    avisoBreve(rotuloCapitulo(capitulos.indexOfLast { it.inicioMs <= ir }.coerceAtLeast(0)))
    return true
}
