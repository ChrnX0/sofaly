package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** O guardado do navegador que saiu da BrowserActivity (refatoração G, 04/12/2026): mesmas chaves, um perfil não vê o outro. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class BrowserStoreTest {
    private val app = RuntimeEnvironment.getApplication()
    private var perfil = ""
    private val s = BrowserStore(app) { perfil }

    @Test fun mesmasChavesDeAntes() {
        perfil = "p-ana"
        s.saveFavorites(BrowserFavorites.add(emptyList(), "https://exemplo.com/", "Exemplo"))
        s.addToHistory("https://exemplo.com/a", "A")
        s.saveZoom("https://exemplo.com/a", 150)
        assertTrue(app.getSharedPreferences("browser_favs", 0).contains("favs:p-ana"))
        assertTrue(app.getSharedPreferences("browser_hist", 0).contains("hist:p-ana"))
        assertTrue(app.getSharedPreferences("browser_zoom", 0).contains("zoom:p-ana"))
        assertEquals(150, s.zoomFor("https://exemplo.com/outra"))
    }

    @Test fun cadaPerfilOSeu() {
        perfil = "p-ana"; s.addToHistory("https://exemplo.com/a", "A")
        perfil = "p-bia"
        assertTrue(s.history().isEmpty())
        assertTrue(s.favorites().isEmpty())
        perfil = "p-ana"
        assertEquals(listOf("https://exemplo.com/a"), s.history().map { it.url })
        s.clearHistory()
        assertTrue(s.history().isEmpty())
    }

    @Test fun paginaEmBrancoNaoEntra() {
        s.addToHistory("about:blank", "")
        assertTrue(s.history().isEmpty())
    }
}
