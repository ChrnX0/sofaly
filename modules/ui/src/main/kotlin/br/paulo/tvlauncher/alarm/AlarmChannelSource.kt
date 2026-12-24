package br.paulo.tvlauncher.alarm

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import br.paulo.tvlauncher.player.FormatoAoVivo
import br.paulo.tvlauncher.player.LiveRecusa
import br.paulo.tvlauncher.player.PlayerEngine
import br.paulo.tvlauncher.player.VodLoadPolicy

/**
 * O endereço do canal que acorda (24/12/2026). Porquê: há provedor que recusa o `.ts` (403) e só atende o `.m3u8` do mesmo
 * canal (FormatoAoVivo). A TV ao vivo troca de formato; o despertador tocava só o `.ts` e caía sempre no som suave.
 * Como: começa pelo que a TV ao vivo já anotou do servidor e, se der erro de formato, tenta o outro, cada um UMA vez.
 *
 * Só LÊ as anotações: quem as grava é o processo :player, e gravar daqui (outro processo, com a cópia em memória talvez
 * velha) apagaria o que ele guardou no mesmo arquivo. Por isso também não basta confiar nelas: o erro decide.
 */
class AlarmChannelSource(url: String, asTs: Boolean = false) {
    /** [asTs] = o servidor manda MPEG-TS dentro do .m3u8: abrir sem o tipo HLS. */
    data class Attempt(val url: String, val asTs: Boolean = false) {
        fun item(): MediaItem = PlayerEngine.item(url).apply { if (asTs) setMimeType(MimeTypes.VIDEO_MP2T) }.build()
    }

    var current = Attempt(url, asTs)
        private set
    private val tried = hashSetOf(current)

    /** O próximo formato a tentar depois de [error], ou null: não é erro de formato, ou os formatos acabaram. */
    fun next(error: Throwable): Attempt? {
        val hls = PlayerEngine.isHls(current.url)
        val n = when {
            LiveRecusa.recusa(VodLoadPolicy.httpStatus(error)) -> FormatoAoVivo.paraHls(current.url)?.let { Attempt(it) }
            hls && !current.asTs && FormatoAoVivo.cabecalhoNaoEHls(error) -> current.copy(asTs = true)
            current.asTs && FormatoAoVivo.extratorNaoLe(error) -> current.copy(asTs = false)
            else -> null
        } ?: return null
        if (!tried.add(n)) return null
        current = n
        return n
    }

    companion object {
        fun of(ctx: Context, url: String): AlarmChannelSource {
            val u = FormatoAoVivo.aplicar(ctx, url)
            return AlarmChannelSource(u, PlayerEngine.isHls(u) && FormatoAoVivo.tsDireto(ctx, u))
        }
    }
}
