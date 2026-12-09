package br.paulo.tvlauncher.player

import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData

/**
 * Onde o tempo do canal ao vivo vai (#1595): uma linha por etapa no logcat (tag TvLauncher.Etapas), em ms desde o
 * `prepare()`. Mostra manifesto, cada segmento (pedido -> chegou), decodificador e o 1º quadro. Só tipo e tempo:
 * nunca o endereço (tem a senha da lista). Ler: `adb logcat -d -s TvLauncher.Etapas`.
 */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class EtapasCanal : AnalyticsListener {
    private var zero = 0L

    /** Chamar logo antes do `prepare()`. */
    fun marcar() { zero = SystemClock.elapsedRealtime(); Log.i(TAG, "prepare") }

    private fun t() = SystemClock.elapsedRealtime() - zero
    private fun tipo(d: MediaLoadData) = when (d.dataType) {
        C.DATA_TYPE_MANIFEST -> "manifesto"
        C.DATA_TYPE_MEDIA -> "segmento"
        C.DATA_TYPE_MEDIA_INITIALIZATION -> "init"
        else -> "tipo${d.dataType}"
    }

    override fun onLoadStarted(e: AnalyticsListener.EventTime, l: LoadEventInfo, d: MediaLoadData) {
        if (zero > 0) Log.i(TAG, "+${t()} ${tipo(d)} pedido")
    }
    override fun onLoadCompleted(e: AnalyticsListener.EventTime, l: LoadEventInfo, d: MediaLoadData) {
        if (zero > 0) Log.i(TAG, "+${t()} ${tipo(d)} chegou ${l.loadDurationMs}ms ${l.bytesLoaded}B")
    }
    override fun onVideoDecoderInitialized(e: AnalyticsListener.EventTime, nome: String, inicio: Long, dur: Long) {
        if (zero > 0) Log.i(TAG, "+${t()} decodificador pronto (${dur}ms)")
    }
    override fun onPlaybackStateChanged(e: AnalyticsListener.EventTime, estado: Int) {
        if (zero > 0) Log.i(TAG, "+${t()} estado=${when (estado) { Player.STATE_READY -> "pronto"; Player.STATE_BUFFERING -> "carregando"; else -> estado }}")
    }
    override fun onRenderedFirstFrame(e: AnalyticsListener.EventTime, saida: Any, ms: Long) {
        if (zero > 0) { Log.i(TAG, "+${t()} 1o quadro"); zero = 0L }
    }

    private companion object { const val TAG = "TvLauncher.Etapas" }
}
