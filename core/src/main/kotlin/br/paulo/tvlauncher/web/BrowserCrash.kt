package br.paulo.tvlauncher.web

/**
 * Página que derruba o motor do navegador (02/12/2026). Porquê: numa TV de 32 bits com pouca memória o Android mata
 * o processo de desenho da página; sem tratamento o WebView derruba o navegador inteiro e o usuário volta à tela inicial sem
 * saber o que houve (queixa repetida dos rivais: "o site fecha o navegador"). Para quê: o navegador se refaz sozinho na
 * mesma página. Como: [reabrir] diz o endereço para reabrir; se a mesma tela já caiu há menos de [JANELA_MS], volta à página
 * inicial em vez de entrar em ciclo de quedas. Só lógica, sem Android: BrowserCrashTest confere.
 */
object BrowserCrash {
    const val JANELA_MS = 30_000L

    /** [ultimaQuedaMs] = instante da queda anterior (0 = nenhuma). */
    fun reabrir(ultimaQuedaMs: Long, agoraMs: Long, urlAtual: String, inicio: String): String =
        if (ultimaQuedaMs > 0 && agoraMs - ultimaQuedaMs in 0 until JANELA_MS) inicio
        else urlAtual.ifBlank { inicio }
}
