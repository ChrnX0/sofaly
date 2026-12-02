package br.paulo.tvlauncher.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Tentativas do Media3 no player de filmes e séries (caça 02/12/2026): as de sempre, menos para o arquivo que o
 * servidor diz que não existe (404, 410, [PlaybackFailure.noRetry]). O padrão do Media3 pedia esse arquivo 4 vezes
 * (0, 1, 2 e 3 s) antes de dar o erro à tela. A TV ao vivo não usa esta regra.
 */
@OptIn(UnstableApi::class)
class VodLoadPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (PlaybackFailure.noRetry(httpStatus(info.exception))) C.TIME_UNSET else super.getRetryDelayMsFor(info)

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
