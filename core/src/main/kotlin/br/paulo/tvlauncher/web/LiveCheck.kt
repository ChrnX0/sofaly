package br.paulo.tvlauncher.web

/**
 * "A live está no ar?" sem gastar nada (02/12/2026): lê a página `https://www.youtube.com/@canal/live` que qualquer
 * navegador abre.
 *
 * Porquê: um canal pode estar sem live no momento (evento agendado, fora do ar), e a pessoa não deve apertar OK e ver
 * tela preta. Para quê: a lista mostra "ao vivo" ou "fora do ar" antes de abrir. Como: [parse] olha o texto da página
 * (conferido hoje com Record News, CNN Brasil, SBT News e Jovem Pan News ao vivo, e TV Brasil/TV Senado agendadas):
 * "assistindo agora" ou "isLiveNow":true = no ar; "aguardando", "isLiveNow":false ou LIVE_STREAM_OFFLINE = agendada; sem
 * nenhum desses sinais = fora do ar. Quem busca a página (a TV, pelo IP da casa) e guarda o resultado por alguns
 * minutos fica fora daqui. Só lógica, testada em LiveCheckTest.
 */
object LiveCheck {
    enum class State { LIVE, SCHEDULED, OFFLINE }

    /** Endereço da página que diz se há live agora. */
    fun pageUrl(c: LiveChannels.Channel): String = "https://www.youtube.com/${c.youtubePath}/live"

    fun parse(html: String?): State {
        val h = html.orEmpty()
        if (h.isEmpty()) return State.OFFLINE
        // Ao vivo vem primeiro: a página de uma live no ar traz "assistindo agora" (pt) ou "watching now" (en).
        if (h.contains("assistindo agora") || h.contains("watching now") || h.contains("\"isLiveNow\":true")) return State.LIVE
        if (h.contains("\"isLiveNow\":false") || h.contains("LIVE_STREAM_OFFLINE") || h.contains("aguardando") || h.contains("waiting")) return State.SCHEDULED
        return State.OFFLINE
    }

    /** Quanto tempo vale um resultado guardado: a lista não busca a mesma página várias vezes seguidas. */
    const val CACHE_MS = 5 * 60 * 1000L
}
