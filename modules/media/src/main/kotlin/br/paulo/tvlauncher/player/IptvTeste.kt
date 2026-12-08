package br.paulo.tvlauncher.player

import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.TvDeVolta

/**
 * Diagnóstico do 403 no stream (07/12/2026, Sala): `EXTRAS --es o iptv_teste --ei canal N` pede o canal N da lista em .ts e
 * em .m3u8, UM pedido de cada, sem repetir, e anota só o código HTTP, o host que respondeu (depois dos saltos) e o tempo.
 * Nunca usuário, senha nem o endereço inteiro, nem no resultado nem no log (a exceção entra só pelo nome da classe).
 * Lista que não é Xtream: um pedido só, no endereço do canal. O corpo do vídeo não é lido (a conexão fecha na saída).
 */
object IptvTeste {
    private const val TAG = "TvLauncher.IptvTeste"
    @Volatile var ultimo: String = "ainda não rodou"
        private set

    class Resultado(val formato: String, val codigo: Int?, val host: String?, val ms: Long, val falha: String?,
                    val tipo: String? = null, val inicio: String? = null)

    /** Uma linha curta, sem segredo. Pura (IptvTesteTest). */
    fun linha(r: Resultado): String = buildString {
        append(r.formato).append(": ")
        if (r.codigo != null) append("HTTP ").append(r.codigo) else append("sem resposta (").append(r.falha ?: "?").append(")")
        r.host?.let { append(", host ").append(it) }
        append(", ").append(r.ms).append(" ms")
        r.tipo?.let { append(", tipo ").append(it) }
        r.inicio?.let { append(", início ").append(it) }
    }

    /** O que o corpo parece ser pelos primeiros bytes: playlist (#EXTM3U), MPEG-TS (0x47) ou outro. Pura. */
    fun inicioDe(b: ByteArray?): String? {
        if (b == null) return "leitura falhou"
        if (b.isEmpty()) return "vazio"
        val txt = b.take(7).map { it.toInt().toChar() }.joinToString("")
        val hex = b.take(8).joinToString(" ") { "%02x".format(it.toInt() and 0xff) }
        val quem = when {
            txt == "#EXTM3U" -> "playlist"
            (b[0].toInt() and 0xff) == 0x47 -> "mpegts"
            else -> "outro"
        }
        return "$quem ($hex)"
    }

    /** Só o tipo MIME, sem parâmetros. Pura. */
    fun tipoDe(h: String?): String? = h?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /** Os endereços a testar: .ts e .m3u8 do Xtream, ou o único da lista. Pura. */
    fun enderecos(url: String): List<Pair<String, String>> {
        val o = TvDeVolta.origem(url) ?: return listOf("endereço do canal" to url)
        return listOf("ts" to Xtream.urlCanal(o.conta, o.streamId, "ts"), "m3u8" to Xtream.urlCanal(o.conta, o.streamId, "m3u8"))
    }

    /** Provedor que devolve 200 com corpo vazio ao nosso User-Agent (Sala, 08/12/2026): repete o .m3u8 com o de um player conhecido. Pura. */
    fun outrosAgentes(base: List<Pair<String, String>>): List<Triple<String, String, String?>> =
        base.filter { it.first == "m3u8" }.map { Triple("m3u8 com User-Agent VLC", it.second, "VLC/3.0.20 LibVLC/3.0.20") }

    /** O host do endereço, e só ele. Pura. */
    fun hostDe(url: String?): String? = url?.let { runCatching { java.net.URL(it).host }.getOrNull() }

    /** Até 8 bytes do corpo. Leitura em laço: `readNBytes` só existe no Android 13+ e na TV da Sala falhava em silêncio. */
    private fun primeirosBytes(r: Http.Response): ByteArray? = runCatching {
        r.stream()?.use { ins ->
            val b = ByteArray(8); var n = 0
            while (n < 8) { val k = ins.read(b, n, 8 - n); if (k < 0) break; n += k }
            b.copyOf(n)
        }
    }.getOrNull()

    fun pedir(formato: String, url: String, agente: String): Resultado {
        val t0 = System.nanoTime()
        fun ms() = (System.nanoTime() - t0) / 1_000_000
        return try {
            Http.call(Http.Request(url, connectMs = 8_000, readMs = 8_000, userAgent = agente, useCaches = false)) { r ->
                Resultado(formato, r.code, hostDe(r.url), ms(), null, tipoDe(r.header("Content-Type")),
                    if (r.code in 200..299) inicioDe(primeirosBytes(r)) else null)
            }
        } catch (e: Exception) { Resultado(formato, null, hostDe(url), ms(), e.javaClass.simpleName) }
    }

    /** Roda o teste do canal [numero] e guarda o texto em [ultimo]. Rede: FORA da thread da tela. */
    fun rodar(ctx: Context, numero: Int): String {
        val canal = runCatching { PlayerCarga.canaisDoCache(ctx) }.getOrDefault(emptyList()).firstOrNull { it.numero == numero }
        val texto = if (canal == null) "canal $numero não está na lista guardada"
        else (enderecos(canal.url).map { Triple(it.first, it.second, null as String?) } + outrosAgentes(enderecos(canal.url))).joinToString("\n") { (f, u, a) -> linha(pedir(f, u, a ?: canal.agenteUsuario.ifEmpty { "TvLauncher-Player/1.0" })) }
        ultimo = "canal $numero\n$texto"
        Log.i(TAG, ultimo.replace('\n', ' '))
        return ultimo
    }
}
