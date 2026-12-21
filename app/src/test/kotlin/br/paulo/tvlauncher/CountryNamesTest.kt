package br.paulo.tvlauncher

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** O nome do país segue o idioma PEDIDO, nunca o `Locale.getDefault()` do processo (idioma por app, #1608). */
class CountryNamesTest {
    @Test fun seguePeloIdiomaPedidoMesmoComDefaultDiferente() {
        val antes = Locale.getDefault()
        try {
            Locale.setDefault(Locale("pt", "BR"))
            assertEquals("United States", CountryNames.nome("us", Locale.US))
            assertEquals("Estados Unidos", CountryNames.nome("US", Locale("pt", "BR")))
        } finally {
            Locale.setDefault(antes)
        }
    }

    @Test fun codigoInvalidoDaVazio() {
        assertEquals("", CountryNames.nome("", Locale.US))
        assertEquals("", CountryNames.nome("USA", Locale.US))
    }
}
