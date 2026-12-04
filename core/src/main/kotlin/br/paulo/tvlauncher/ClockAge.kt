package br.paulo.tvlauncher

/**
 * Idade de uma marca de hora (relógio errado, caça de 04/12/2026). `agora - marca < validade` parece inofensivo, mas se a
 * marca ficou no FUTURO (a TV ligou com a data adiantada, ou alguém acertou a data à mão e depois voltou) a conta dá
 * negativa e o "ainda vale" fica verdadeiro até o relógio alcançar a marca: anos sem atualizar a lista de canais, sem
 * aviso de chuva, sem catálogo novo. Aqui uma marca mais de [FOLGA_MS] no futuro conta como velhíssima, e quem
 * pergunta atualiza (e grava uma marca nova, com o relógio certo).
 *
 * Uso: `ClockAge.of(marca) < validade` no lugar de `agora - marca < validade` (`ClockAgeGateTest`).
 */
object ClockAge {
    /** Folga para relógios de arquivo com resolução grossa (FAT do pendrive arredonda para 2 s). */
    const val FOLGA_MS = 60_000L

    fun of(since: Long, now: Long = System.currentTimeMillis()): Long = when {
        since > now + FOLGA_MS -> Long.MAX_VALUE
        since > now -> 0L
        else -> now - since
    }
}
