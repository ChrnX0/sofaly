package br.paulo.tvlauncher.web

import br.paulo.tvlauncher.web.NoClientNavigation.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

class NoClientNavigationTest {
    // Revisão 02/12/2026: sem toque e sem redirecionamento o WebView sem cliente recusa; a primeira versão carregava no player.
    @Test fun semToqueESemRedirecionamentoRecusa() {
        assertEquals(Decision.DENY, NoClientNavigation.decide("https://www.youtube.com/watch?v=x", hasGesture = false, isRedirect = false))
        assertEquals(Decision.DENY, NoClientNavigation.decide("about:blank", hasGesture = false, isRedirect = false))
    }

    @Test fun comToqueOuRedirecionamentoViraIntent() {
        assertEquals(Decision.INTENT, NoClientNavigation.decide("https://www.youtube.com/watch?v=x", hasGesture = true, isRedirect = false))
        assertEquals(Decision.INTENT, NoClientNavigation.decide("intent://x#Intent;scheme=https;end", hasGesture = false, isRedirect = true))
    }

    @Test fun aboutFicaNoWebView() {
        assertEquals(Decision.LOAD, NoClientNavigation.decide("about:blank", hasGesture = true, isRedirect = false))
        assertEquals(Decision.LOAD, NoClientNavigation.decide("about:srcdoc", hasGesture = false, isRedirect = true))
    }
}
