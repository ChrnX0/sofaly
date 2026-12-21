package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Navegador (#2267): a WebView nasce dois `post` depois do onCreate, mas a barra já aceita OK. Mais, Favoritos,
 * Endereço, Abas e Tocar leem `web` (lateinit) e fechavam o navegador se apertados antes da página. Cada um passa
 * por webPronto() no clique (Depuração, 16/12/2026).
 */
class BrowserBotoesAntesDaPaginaTest {
    @Test fun botoesDaBarraEsperamAPagina() {
        val t = CodeSource.file("BrowserActivity.kt").readText()
        for (acao in listOf("tocarNoSofaly()", "abrirAbas()", "pedirEndereco()", "abrirFavoritos()", "abrirMais()")) {
            assertTrue("botão de $acao sem webPronto()", "setOnClickListener { if (webPronto()) $acao }" in t)
        }
    }
}
