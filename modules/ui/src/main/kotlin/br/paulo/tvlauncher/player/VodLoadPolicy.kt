package br.paulo.tvlauncher.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Tentativas do Media3 no player de filmes e séries (caça 02/12/2026): as de sempre, menos para o que pedir de novo não
 * muda ([PlaybackFailure.noRetry]): 401 e o 512 do Xtream (conta recusada) sempre, e 404/410 só enquanto o vídeo ainda
 * não tocou ([started] = a tela já viu o 1º STATE_READY). Com o vídeo tocando, um 404 é de um pedaço do HLS (Xtream
 * .m3u8, transcode do Plex/Jellyfin) e segue as tentativas do Media3 e depois as da tela. O padrão do Media3 pedia o
 * arquivo inexistente 4 vezes (0, 1, 2 e 3 s) antes de dar o erro à tela. A TV ao vivo não usa esta regra.
 *
 * [started] é lido na thread de carga do Media3 (a tela grava numa @Volatile).
 */
@OptIn(UnstableApi::class)
class VodLoadPolicy(private val started: () -> Boolean = { false }) : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (PlaybackFailure.noRetry(httpStatus(info.exception), started())) C.TIME_UNSET else super.getRetryDelayMsFor(info)

    companion object {
        /** O status HTTP que derrubou o pedido (procura na corrente de causas), ou null se não houve resposta. */
        fun httpStatus(t: Throwable?): Int? {
            var x = t
            var n = 0
            while (x != null && n++ < 16) {
                (x as? HttpDataSource.InvalidResponseCodeException)?.let { return it.responseCode }
                x = x.cause
            }
            return null
        }
    }
}
