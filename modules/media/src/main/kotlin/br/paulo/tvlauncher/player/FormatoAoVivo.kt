package br.paulo.tvlauncher.player

import android.content.Context
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.TvDeVolta

/**
 * Formato do canal ao vivo do Xtream: `.ts` (padrão) ou `.m3u8` (HLS). Sala, 07/12/2026: o provedor novo recusa `.ts`
 * (HTTP 403) e atende `.m3u8` (HTTP 200) no mesmo canal. Duas fontes decidem, e as duas só trocam para HLS:
 *  - o login da conta lista `allowed_output_formats` sem `ts` ([Xtream.soHls]);
 *  - o 403 do `.ts` na hora de tocar: a tela troca para `.m3u8` ([paraHls]) e o servidor fica anotado ([lembrarHls]).
 * Anotado, todo canal desse servidor abre em `.m3u8` ([aplicar]). A chave é só o servidor (host), nunca usuário/senha.
 * Lista M3U comum (sem /live/<usuário>/<senha>/<id>.ts) não é tocada.
 */
object FormatoAoVivo {
    private fun chave(host: String) = "hls:" + host.lowercase()

    /** O `.m3u8` do mesmo canal, ou null se o endereço não é um `.ts` de painel Xtream (/live/usuário/senha/id.ts). Pura. */
    fun paraHls(url: String): String? {
        val semQuery = url.trim().substringBefore('?').substringBefore('#')
        if (!semQuery.endsWith(".ts", ignoreCase = true) || !semQuery.contains("/live/")) return null
        val o = TvDeVolta.origem(url) ?: return null
        return Xtream.urlCanal(o.conta, o.streamId, "m3u8")
    }

    private fun hostDe(url: String): String? = runCatching { java.net.URL(url).host }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** Anota que este servidor só atende HLS. */
    fun lembrarHls(ctx: Context, url: String) {
        val h = hostDe(url) ?: return
        ctx.getSharedPreferences(Prefs.PLAYER, Context.MODE_PRIVATE).edit().putBoolean(chave(h), true).apply()
    }

    fun deveUsarHls(ctx: Context, url: String): Boolean {
        val h = hostDe(url) ?: return false
        return ctx.getSharedPreferences(Prefs.PLAYER, Context.MODE_PRIVATE).getBoolean(chave(h), false)
    }

    /** O endereço a tocar: o `.m3u8` se o servidor está anotado como só-HLS, senão o próprio [url]. */
    fun aplicar(ctx: Context, url: String): String =
        if (deveUsarHls(ctx, url)) paraHls(url) ?: url else url

    /**
     * Servidor que responde ao .m3u8 com MPEG-TS direto (Sala, 08/12/2026: "Input does not start with the #EXTM3U header").
     * Forçar o mime M3U8 nele dá erro; sem o mime de HLS o canal abre como TS. Só o host é guardado.
     */
    private fun chaveTs(host: String) = "tsdireto:" + host.lowercase()
    fun tsDireto(ctx: Context, url: String): Boolean {
        val h = runCatching { java.net.URL(url).host }.getOrNull() ?: return false
        return ctx.getSharedPreferences(Prefs.PLAYER, Context.MODE_PRIVATE).getBoolean(chaveTs(h), false)
    }
    fun lembrarTsDireto(ctx: Context, url: String) {
        val h = runCatching { java.net.URL(url).host }.getOrNull() ?: return
        ctx.getSharedPreferences(Prefs.PLAYER, Context.MODE_PRIVATE).edit().putBoolean(chaveTs(h), true).apply()
    }

    /** Desfaz a anotação: o servidor afinal entrega playlist de verdade (Sala, 08/12/2026: o .m3u8 vazio de um canal marcou o servidor como TS direto). */
    fun esquecerTsDireto(ctx: Context, url: String) {
        val h = runCatching { java.net.URL(url).host }.getOrNull() ?: return
        ctx.getSharedPreferences(Prefs.PLAYER, Context.MODE_PRIVATE).edit().remove(chaveTs(h)).apply()
    }

    /** Nenhum extrator do Media3 leu o conteúdo (o TS não era TS)? Olha a corrente de causas. Pura. */
    fun extratorNaoLe(erro: Throwable?): Boolean {
        var e = erro; var n = 0
        while (e != null && n++ < 8) {
            if (e.message.orEmpty().contains("None of the available extractors", ignoreCase = true)) return true
            e = e.cause
        }
        return false
    }

    /** O erro diz que o "m3u8" não começa com #EXTM3U? Olha a corrente de causas. Pura. */
    fun cabecalhoNaoEHls(erro: Throwable?): Boolean {
        var e = erro; var n = 0
        while (e != null && n++ < 8) {
            val m = e.message.orEmpty()
            if (m.contains("EXTM3U", ignoreCase = true)) return true
            e = e.cause
        }
        return false
    }
}
