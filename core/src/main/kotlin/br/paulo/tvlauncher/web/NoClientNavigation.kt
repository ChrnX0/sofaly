package br.paulo.tvlauncher.web

/**
 * O que o WebView faz com uma navegação da página quando a tela não tem WebViewClient (o padrão do Chromium,
 * AwContentsClient.sendBrowsingIntent), para uma tela que passou a ter cliente só por outro motivo (o LiveTvActivity, que
 * ganhou o onRenderProcessGone em 02/12/2026) continuar igual.
 *
 * Porquê (revisão 02/12/2026): a primeira versão deixava carregar dentro do player a navegação sem toque do usuário e sem
 * redirecionamento (um script da página trocava a live por outra página); o padrão do WebView RECUSA essa. Como:
 * sem toque e sem redirecionamento, [DENY]; "about:" fica no WebView ([LOAD]); o resto vira um Intent BROWSABLE ([INTENT]),
 * e se nada abrir o Intent, carrega no WebView como o Chromium faz. Puro, testado em NoClientNavigationTest.
 */
object NoClientNavigation {
    enum class Decision { DENY, LOAD, INTENT }

    fun decide(url: String, hasGesture: Boolean, isRedirect: Boolean): Decision = when {
        !hasGesture && !isRedirect -> Decision.DENY
        url.startsWith("about:") -> Decision.LOAD
        else -> Decision.INTENT
    }
}
