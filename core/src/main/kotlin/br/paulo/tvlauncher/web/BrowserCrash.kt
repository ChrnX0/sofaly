package br.paulo.tvlauncher.web

/**
 * Queda do renderizador do WebView (revisão 02/12/2026, achado F2). Porquê: sem tratar onRenderProcessGone, uma página
 * pesada que estoura a memória da TV de 2 GB derrubava o processo :browser inteiro (todas as abas) e a queda nativa ainda
 * contava para marcar a versão do launcher como ruim. Para quê: a tela troca o WebView morto por um novo e recarrega a
 * página; se a mesma página cai de novo em seguida, para de recarregar (sem laço) e mostra o aviso. Lógica pura, testada
 * em BrowserCrashTest.
 */
object BrowserCrash {
    /** Janela em que as quedas contam juntas. */
    const val WINDOW_MS = 60_000L
    /** Quedas na janela que ainda recarregam a página; a seguinte só mostra o aviso. */
    const val MAX_RELOADS = 2

    /** As quedas ainda na janela, já com a de agora ([now]); relógio que voltou atrás descarta as antigas. */
    fun record(times: List<Long>, now: Long): List<Long> = times.filter { now - it in 0 until WINDOW_MS } + now

    /** Recarrega a página depois desta queda? [times] é o que [record] devolveu. */
    fun reload(times: List<Long>): Boolean = times.size <= MAX_RELOADS
}
