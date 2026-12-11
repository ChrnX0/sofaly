package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Jellyfin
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

    /** O painel do Jellyfin/Emby lista o aparelho pelo nome do app: Sofaly, não o nome antigo. */
    @Test fun jellyfinSeApresentaComoSofaly() {
        val c = Jellyfin.cabecalho("tv-1", "tok")
        assertTrue(c, c.startsWith("MediaBrowser Client=\"Sofaly\","))
        assertFalse(c, c.contains("TvLauncher"))
        assertTrue(c.contains("DeviceId=\"tv-1\"") && c.contains("Token=\"tok\""))
    }
}
