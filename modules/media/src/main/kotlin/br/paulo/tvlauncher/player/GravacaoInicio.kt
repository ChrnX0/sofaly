package br.paulo.tvlauncher.player

/**
 * Como a gravação acha o canal e começa sem derrubar o player (caça 02/12/2026: "Gravar 1 hora" fechava o player e a TV
 * voltava para a HOME, sem erro nenhum no Diagnóstico; revisão na TV, v483661).
 *
 * O GravacaoServico roda no ":player", o MESMO processo do PlayerActivity. Antes ele relia o cache de canais inteiro
 * (PlayerCarga.canaisDoCache: o texto da lista, que chega a dezenas de MB, e a árvore do org.json por cima) só para achar
 * UM canal que a tela já tinha na memória. No heap curto do :player (sem largeHeap, ver PausaAoVivo) isso se somava à
 * lista que o player já guarda e aos 16 MB do CanoAoVivo.
 *
 * Causa MAIS PROVÁVEL (falta de memória ao reler o cache), NÃO confirmada na TV: o OutOfMemoryError não é Exception e
 * passaria pelo `catch (e: Exception)` do serviço e pelo do Fundo, derrubando o processo com o player junto. Mas o
 * "nenhum erro" não fecha bem com isso: quando o tratador de quedas roda a pilha já foi desfeita (a memória do cache pode
 * ter voltado) e o próprio Android ainda anota FATAL EXCEPTION/data_app_crash. Outras causas que dão o mesmo sintoma e
 * que esta troca NÃO resolve: queda nativa (FfExtrator/libavformat ou o decoder quando o player passa a ler
 * gravando://) e o lmkd matando o :player por memória (LOW_MEMORY; aqui só ajuda gastar menos). Para a próxima vez, o
 * motivo real que o Android guarda (ApplicationExitInfo) de cada saída do :player vai para o registro de erros
 * (observer/PlayerExits.kt; `ERROS`/Diagnóstico).
 *
 * Puro (sem Android), com teste JVM (GravacaoInicioTest).
 */
object GravacaoInicio {
    /** Quanto tempo o canal que o player entregou (Gravacoes.gravarAgora) vale para o serviço pegar. */
    const val PEDIDO_VALE_MS = 30_000L

    /**
     * O pedido feito em [em] ainda vale em [agora]? Velho (o serviço nunca chegou a pegar: processo caiu, Intent perdido)
     * não serve e sai da memória: o endereço tem usuário e senha da lista.
     */
    fun pedidoValido(em: Long, agora: Long): Boolean = agora - em in 0..PEDIDO_VALE_MS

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
