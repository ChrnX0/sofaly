package br.paulo.tvlauncher.listen

/**
 * O que a linha de um episódio diz na tela Podcasts (caça 03/12/2026, Sala: pausado, o "Continuar" seguia dizendo
 * "● Tocando agora"). O episódio carregado no player segue o estado REAL dele: tocando (também enquanto conecta, com o
 * tocar pedido) = [Kind.PLAYING]; pausado = [Kind.PAUSED], com quanto falta pela posição de agora. Parado ou no fim o
 * serviço solta o episódio ([live] null) e vale o que está gravado: ouvido, quanto falta ou a duração.
 */
object EpisodeStatus {
    enum class Kind { PLAYING, PAUSED, LISTENED, REMAINING, DURATION }

    /** [remainingMs] em [Kind.PAUSED]/[Kind.REMAINING] (0 = duração desconhecida); [progress] 0..1 ou null (sem barra). */
    data class Status(val kind: Kind, val remainingMs: Long = 0L, val progress: Float? = null)

    /** O episódio carregado no player: [paused] = tocar não pedido; posição e duração de agora (0 = desconhecida). */
    data class Live(val paused: Boolean, val posMs: Long, val durMs: Long)

    /** [live] null = este episódio não é o do player; [saved] = a posição gravada dele, se há. */
    fun of(live: Live?, saved: Podcasts.Posicao?): Status {
        if (live != null) {
            // Do player primeiro (a gravada atrasa até a próxima gravação); antes de o player saber (posição 0, sem
            // duração: ainda abrindo o arquivo), a gravada.
            val pos = live.posMs.takeIf { it > 0 } ?: saved?.ms ?: 0L
            val dur = live.durMs.takeIf { it > 0 } ?: saved?.durMs ?: 0L
            val prog = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else null
            if (!live.paused) return Status(Kind.PLAYING, progress = prog)
            val falta = if (dur > pos) dur - pos else 0L
            return Status(Kind.PAUSED, falta, prog)
        }
        return when {
            saved?.ouvido == true -> Status(Kind.LISTENED)
            saved != null && saved.ms >= Podcasts.MIN_CONTINUAR_MS && saved.durMs > 0 ->
                Status(Kind.REMAINING, (saved.durMs - saved.ms).coerceAtLeast(0L), progresso(saved))
            else -> Status(Kind.DURATION)
        }
    }

    private fun progresso(p: Podcasts.Posicao?): Float? = p?.takeIf { it.durMs > 0 }?.let { (it.ms.toFloat() / it.durMs).coerceIn(0f, 1f) }
}
