package br.paulo.tvlauncher.web

/**
 * Queda do renderizador do WebView (02/12/2026, achado F2; junta as duas versões feitas no mesmo dia). Porquê: numa TV
 * de 2 GB (ou de 32 bits) uma página pesada estoura a memória e o Android mata o processo de desenho da página; sem tratar
 * onRenderProcessGone, o WebView derruba o processo :browser inteiro (todas as abas), o usuário volta à tela inicial sem
 * saber o que houve ("o site fecha o navegador", queixa repetida dos rivais) e a queda nativa ainda conta para marcar a
 * versão do launcher como ruim. Para quê: a tela troca o WebView morto por um novo e reabre a mesma página; se ela cai de
 * novo em seguida, para de recarregar (sem laço): vai uma vez à página inicial e, se até ela cair, fica em branco com o
 * aviso. Lógica pura, testada em BrowserCrashTest.
 */
object BrowserCrash {
    /** Janela em que as quedas contam juntas. */
    const val WINDOW_MS = 60_000L
    /** Quedas na janela que ainda recarregam a página; a seguinte vai à página inicial, e as outras só mostram o aviso. */
    const val MAX_RELOADS = 2

    /** As quedas ainda na janela, já com a de agora ([now]); relógio que voltou atrás descarta as antigas. */
    fun record(times: List<Long>, now: Long): List<Long> = times.filter { now - it in 0 until WINDOW_MS } + now

    /** Recarrega a página depois desta queda? [times] é o que [record] devolveu. */
    fun reload(times: List<Long>): Boolean = times.size <= MAX_RELOADS

    /**
     * O endereço a abrir depois desta queda ([times] é o que [record] devolveu): a mesma página ([current]) enquanto
     * [reload] deixa (sem endereço, a página inicial [start]); esgotadas as recargas, a página inicial uma vez; depois
     * disso null (nada a abrir: fica em branco com o aviso, para a própria página inicial que cai não virar um laço).
     */
    fun reopen(times: List<Long>, current: String, start: String): String? = when {
        reload(times) -> current.ifBlank { start }
        times.size == MAX_RELOADS + 1 -> start
        else -> null
    }
}
