package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserCrashTest {
    private val inicio = "https://home/"

    /** [n] quedas seguidas a partir de [desde], uma por milissegundo (todas dentro da janela). */
    private fun quedas(n: Int, desde: Long = 1_000L): List<Long> {
        var t = emptyList<Long>()
        repeat(n) { t = BrowserCrash.record(t, desde + it) }
        return t
    }

    @Test fun primeirasQuedasRecarregam() {
        var t = BrowserCrash.record(emptyList(), 1_000)
        assertTrue(BrowserCrash.reload(t))
        t = BrowserCrash.record(t, 5_000)
        assertTrue(BrowserCrash.reload(t))
    }

    @Test fun paginaQueCaiSemPararParaDeRecarregar() {
        var t = quedas(BrowserCrash.MAX_RELOADS)
        t = BrowserCrash.record(t, 2_000)
        assertFalse(BrowserCrash.reload(t))
    }

    @Test fun quedasAntigasSaemDaJanela() {
        var t = quedas(5)
        t = BrowserCrash.record(t, 1_000 + BrowserCrash.WINDOW_MS + 10)
        assertEquals(1, t.size)
        assertTrue(BrowserCrash.reload(t))
    }

    @Test fun relogioQueVoltouDescartaAsDeAntes() {
        val t = BrowserCrash.record(listOf(50_000L, 60_000L), 10_000)
        assertEquals(listOf(10_000L), t)
    }

    @Test fun primeiraQuedaReabreAMesmaPagina() =
        assertEquals("https://a/", BrowserCrash.reopen(BrowserCrash.record(emptyList(), 100_000), "https://a/", inicio))

    @Test fun quedaDepoisDaJanelaReabreAMesmaPagina() {
        // As recargas já gastas saem da janela: no limite exato dela a página volta a recarregar.
        val t = BrowserCrash.record(quedas(BrowserCrash.MAX_RELOADS, 10_000), 10_000 + BrowserCrash.MAX_RELOADS - 1 + BrowserCrash.WINDOW_MS)
        assertEquals("https://a/", BrowserCrash.reopen(t, "https://a/", inicio))
    }

    @Test fun quedaDentroDaJanelaVoltaAoInicioParaNaoEntrarEmCiclo() {
        val t = BrowserCrash.record(quedas(BrowserCrash.MAX_RELOADS, 10_000), 20_000)
        assertEquals(inicio, BrowserCrash.reopen(t, "https://a/", inicio))
    }

    @Test fun inicioQueTambemCaiFicaEmBrancoSemLaco() {
        val t = BrowserCrash.record(quedas(BrowserCrash.MAX_RELOADS + 1, 10_000), 20_000)
        assertNull(BrowserCrash.reopen(t, inicio, inicio))
        assertNull(BrowserCrash.reopen(BrowserCrash.record(t, 21_000), "https://a/", inicio))
    }

    @Test fun enderecoVazioVaiParaOInicio() =
        assertEquals(inicio, BrowserCrash.reopen(BrowserCrash.record(emptyList(), 5), "", inicio))
}
