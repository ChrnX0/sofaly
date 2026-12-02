package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserCrashTest {
    private val inicio = "https://home/"

    @Test fun primeiraQuedaReabreAMesmaPagina() =
        assertEquals("https://a/", BrowserCrash.reabrir(0, 100_000, "https://a/", inicio))

    @Test fun quedaDepoisDaJanelaReabreAMesmaPagina() =
        assertEquals("https://a/", BrowserCrash.reabrir(10_000, 10_000 + BrowserCrash.JANELA_MS, "https://a/", inicio))

    @Test fun quedaDentroDaJanelaVoltaAoInicioParaNaoEntrarEmCiclo() =
        assertEquals(inicio, BrowserCrash.reabrir(10_000, 20_000, "https://a/", inicio))

    @Test fun enderecoVazioVaiParaOInicio() =
        assertEquals(inicio, BrowserCrash.reabrir(0, 5, "", inicio))
}
