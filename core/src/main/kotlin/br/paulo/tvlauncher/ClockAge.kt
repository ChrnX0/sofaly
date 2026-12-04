package br.paulo.tvlauncher

/**
 * Idade de uma marca de hora (relógio errado, caça de 04/12/2026). `agora - marca < validade` parece inofensivo, mas se a
 * marca ficou no FUTURO (a TV ligou com a data adiantada, ou alguém acertou a data à mão e depois voltou) a conta dá
 * negativa e o "ainda vale" fica verdadeiro até o relógio alcançar a marca: anos sem atualizar a lista de canais, sem
 * aviso de chuva, sem catálogo novo. Aqui uma marca mais de [FOLGA_MS] no futuro conta como velhíssima, e quem
 * pergunta atualiza (e grava uma marca nova, com o relógio certo).
 *
 * Uso: `ClockAge.of(marca) < validade` no lugar de `agora - marca < validade` (`ClockAgeTest`).
 *
 * Exceção, [elapsed]: quando passar do prazo faz algo DISRUPTIVO (reiniciar a TV, mandar a tecla de energia da LG,
 * congelar um app "sem uso", alertar a família, liberar a trava do reparo automático). Lá a marca no futuro precisa
 * contar como "agora mesmo", senão um reinício sem rede (o relógio volta) dispara o próximo reinício na hora, em laço.
 * Também onde a regra JÁ decidia o que fazer com a marca no futuro (cena do clima que não troca, leitura do descanso
 * ainda válida) e onde a marca é um sentinela `Long.MAX_VALUE` (tela apagada em `SaudeAcesso`).
 */
object ClockAge {
    /** Folga para relógios de arquivo com resolução grossa (FAT do pendrive arredonda para 2 s). */
    const val FOLGA_MS = 60_000L

    fun of(since: Long, now: Long = System.currentTimeMillis()): Long = when {
        since > now + FOLGA_MS -> Long.MAX_VALUE
        since > now -> 0L
        else -> now - since
    }

    /** Idade que nunca adianta o gatilho: marca no futuro = 0 (o mesmo que a conta antiga `agora - marca` dava nos dois sentidos). */
    fun elapsed(since: Long, now: Long = System.currentTimeMillis()): Long = if (since >= now) 0L else now - since
}
