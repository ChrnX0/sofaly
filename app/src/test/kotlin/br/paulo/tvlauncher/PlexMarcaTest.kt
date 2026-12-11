package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Plex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A página do código do Plex (aberta no celular) e os cabeçalhos mostram o mesmo nome: Sofaly, nunca o nome antigo. */
class PlexMarcaTest {
    @Test fun paginaDoCodigoUsaOMesmoNomeDosCabecalhos() {
        val url = Plex.paginaDoCodigo("tv-1", "AB12")
        assertTrue(url, url.contains("context%5Bdevice%5D%5Bproduct%5D=Sofaly"))
        assertFalse(url, url.contains("One", ignoreCase = true))
        assertEquals(Plex.PRODUTO, Plex.cabecalhos("tv-1")["X-Plex-Product"])
        assertTrue(url.contains("clientID=tv-1") && url.contains("code=AB12"))
    }
}
