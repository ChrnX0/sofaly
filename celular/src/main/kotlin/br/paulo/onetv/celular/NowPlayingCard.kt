package br.paulo.onetv.celular

import org.json.JSONObject

/**
 * O cartão "tocando agora" do topo do controle (proposta A, 15/12/2026), como o do app Google TV: capa, título, ⏯,
 * barra de progresso e pular. Lógica pura (sem View), para o teste da JVM: o que a TV mandou em GET /api/extras/tocando
 * vira o que o cartão mostra, e cada botão do cartão vira uma ação ou, se a TV não souber agir, uma tecla.
 */
data class NowPlayingCard(
    val title: String,
    val artist: String,
    val app: String,
    val playing: Boolean,
    /** Posição e duração em ms; -1 = a TV não sabe. Duração -1 com posição conhecida = ao vivo. */
    val positionMs: Long,
    val durationMs: Long,
    val hasCover: Boolean,
) {
    /** Quanto da barra está cheio (0..1), ou null quando não dá para saber (ao vivo, sem posição). */
    val fraction: Float?
        get() = if (positionMs < 0 || durationMs <= 0) null else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

    /** Ao vivo: a TV não dá duração (rádio, canal de TV). A barra some e aparece o selo "Ao vivo". */
    val live: Boolean get() = durationMs < 0

    /** Minutos que faltam, arredondados para cima ("falta 1 min" até o último segundo); null sem barra. */
    val minutesLeft: Int?
        get() = if (fraction == null) null else (((durationMs - positionMs).coerceAtLeast(0) + 59_999) / 60_000).toInt()

    /** Chave do que toca: a capa só é baixada de novo quando ela muda. */
    val coverKey: String get() = "$app|$title|$artist"

    companion object {
        private fun JSONObject.texto(chave: String): String = if (isNull(chave)) "" else optString(chave).trim()

        /** O cartão só aparece com a TV ligada, algo tocando e um título para mostrar; senão null (cartão some). */
        fun from(json: JSONObject?): NowPlayingCard? {
            if (json == null || !json.optBoolean("ligado") || json.optBoolean("nada")) return null
            val titulo = json.texto("titulo")
            if (titulo.isEmpty()) return null
            return NowPlayingCard(
                title = titulo,
                artist = json.texto("artista"),
                app = json.texto("app"),
                playing = json.optBoolean("tocando"),
                positionMs = json.optLong("posicao_ms", -1),
                durationMs = json.optLong("duracao_ms", -1),
                hasCover = json.optBoolean("capa"),
            )
        }

        /** Botões do cartão: a ação que a TV entende em POST /api/extras/tocando, e a tecla que faz o mesmo. */
        enum class Button(val action: String, val key: String) {
            TOGGLE("alternar", "play"),
            PREVIOUS("anterior", ControleTeclas.RETROCEDER),
            NEXT("proxima", ControleTeclas.AVANCAR),
        }

        /**
         * A ação falhou de um jeito que a tecla resolve: 409 (a TV não achou sessão de mídia para comandar), 404 (TV
         * antiga, sem a rota) ou 0 (fora de casa: o relay só leva teclas). Outros erros (401, recusou) não: a tecla
         * daria o mesmo erro, e a linha de situação já mostra.
         */
        fun fallbackToKey(code: Int): Boolean = code == 409 || code == 404 || code == 0
    }
}
