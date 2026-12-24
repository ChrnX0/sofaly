package br.paulo.tvlauncher.player

import android.content.Context
import java.io.InputStream

/**
 * O canal da gravação no formato que o servidor atende (rodada final, 24/12/2026).
 * Porquê: há provedor que recusa o `.ts` (403) e só atende o `.m3u8` ([FormatoAoVivo]). A tela já trocava de formato; a
 * gravação pedia sempre o `.ts` da lista, era recusada em todas as tentativas e o canal que tocava não gravava.
 * Para quê: o que dá para assistir dá para gravar, também a agendada num servidor que a tela ainda não abriu.
 * Como: a mesma regra e a mesma anotação da tela. Só anota depois que o `.m3u8` abriu.
 */
object RecordingFormat {
    fun open(ctx: Context, c: Canal): InputStream {
        val url = FormatoAoVivo.aplicar(ctx, c.url)
        return try { GravacaoCanal.abrir(url, c.agenteUsuario) } catch (e: GravacaoCanal.HttpRecusado) {
            val hls = FormatoAoVivo.paraHls(url)?.takeIf { LiveRecusa.recusaFormato(e.codigo) } ?: throw e
            GravacaoCanal.abrir(hls, c.agenteUsuario).also { FormatoAoVivo.lembrarHls(ctx, c.url) }
        }
    }
}
