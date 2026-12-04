package br.paulo.tvlauncher.web

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.Http
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Estado de cada canal da TV ao vivo (02/12/2026), com guarda de [LiveCheck.CACHE_MS].
 *
 * Porquê: a lista precisa dizer "ao vivo" ou "fora do ar" antes de a pessoa apertar OK, sem raspagem paga. Para quê: só
 * mostra como ao vivo o que está no ar de verdade. Como: canal do YouTube = lê a página `/live` do canal ([LiveCheck.parse],
 * um GET comum, pelo IP da casa); canal com fluxo oficial ([LiveChannels.Channel.hls]) = ao vivo quando o manifesto HLS
 * responde com `#EXTM3U`. O resultado fica em memória por 5 minutos, então abrir a lista de novo não refaz as buscas.
 * [fetch] é trocável para o teste. Nunca lança: erro de rede vira "fora do ar".
 */
object LiveStatus {
    private class Entry(val state: LiveCheck.State, val at: Long)
    private val cache = ConcurrentHashMap<String, Entry>()

    private fun defaultFetch(url: String): String? = try {
        // 3 MB: a página /live do YouTube passa de 1 MB. O texto "assistindo agora" só vem em português com este cabeçalho.
        Http.getText(url, maxBytes = 3_000_000, cut = true, headers = mapOf("Accept-Language" to "pt-BR,pt;q=0.9,en;q=0.5"))
    } catch (e: IOException) { null }

    /** O que já se sabe e ainda vale (menos de [LiveCheck.CACHE_MS]); null = precisa buscar. */
    fun cached(c: LiveChannels.Channel, now: Long = System.currentTimeMillis()): LiveCheck.State? =
        cache[c.id]?.takeIf { ClockAge.of(it.at, now) < LiveCheck.CACHE_MS }?.state

    fun check(c: LiveChannels.Channel, now: Long = System.currentTimeMillis(), fetch: (String) -> String? = ::defaultFetch): LiveCheck.State {
        cached(c, now)?.let { return it }
        val s = c.hls?.let { if (fetch(it)?.contains("#EXTM3U") == true) LiveCheck.State.LIVE else LiveCheck.State.OFFLINE }
            ?: LiveCheck.parse(fetch(LiveCheck.pageUrl(c)))
        cache[c.id] = Entry(s, now)
        return s
    }

    /** Só para o teste: esquece tudo. */
    fun clear() = cache.clear()
}
