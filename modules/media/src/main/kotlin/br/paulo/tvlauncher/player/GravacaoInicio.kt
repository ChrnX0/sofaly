package br.paulo.tvlauncher.player

/**
 * Como a gravação acha o canal e começa sem derrubar o player (caça 02/12/2026: "Gravar 1 hora" fechava o player e a TV
 * voltava para a HOME, sem erro nenhum no Diagnóstico; revisão na TV, v483661).
 *
 * O GravacaoServico roda no ":player", o MESMO processo do PlayerActivity. Antes ele relia o cache de canais inteiro
 * (PlayerCarga.canaisDoCache: o texto da lista, que chega a dezenas de MB, e a árvore do org.json por cima) só para achar
 * UM canal que a tela já tinha na memória. No heap curto do :player (sem largeHeap, ver PausaAoVivo) isso se somava à
 * lista que o player já guarda e aos 16 MB do CanoAoVivo. O OutOfMemoryError que sai disso não é Exception: passava
 * pelo `catch (e: Exception)` do serviço e pelo do Fundo e derrubava o processo inteiro, com o player junto. E, sem
 * memória, o RegistroErros também não conseguia escrever: por isso "nenhum erro".
 *
 * Puro (sem Android), com teste JVM (GravacaoInicioTest).
 */
object GravacaoInicio {
    /**
     * O canal [id] para gravar, do mais barato para o mais caro: o que o player pediu (a variante que está tocando, com o
     * endereço dela), senão o da lista que a tela aberta já tem, e só por último o cache em disco ([cache], que só é lido
     * se nada antes servir: é ele que pesa).
     */
    fun achar(id: String, pedido: Canal?, naTela: (() -> List<Canal>)?, cache: () -> List<Canal>): Canal? {
        pedido?.takeIf { it.id == id }?.let { return it }
        naTela?.invoke()?.firstOrNull { it.id == id }?.let { return it }
        return cache().firstOrNull { it.id == id }
    }

    /**
     * Roda o começo da gravação numa thread de fundo. QUALQUER falha, inclusive Error (falta de memória), vira
     * [aoFalhar] e nunca sobe: uma exceção solta numa thread do ":player" fecha o processo, e o player com ele.
     */
    fun protegido(tarefa: () -> Unit, aoFalhar: (Throwable) -> Unit) {
        try { tarefa() } catch (e: Throwable) { runCatching { aoFalhar(e) } }
    }
}
