package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.HomeConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Refatoração G (08/12/2026): as constantes da HOME saíram do companion da MainActivity para HomeConstants, com os mesmos valores. */
class HomeConstantsTest {
    @Test fun mainActivitySemCompanion() {
        val ma = CodeSource.file("MainActivity.kt").readText()
        assertFalse("o companion da MainActivity voltou: constantes da HOME vão em HomeConstants", "companion object" in ma)
    }

    @Test fun mesmosValores() {
        assertEquals(28, HomeConstants.TOPO_PALCO)
        assertEquals(48, HomeConstants.ALTURA_TOPO)
        assertEquals("cruz", HomeConstants.PREFS_CRUZ)
        assertEquals("cruz_apps", HomeConstants.PREFS_CRUZ_APPS)
        assertEquals(9, HomeConstants.CONTINUAR_MAX)
        assertEquals(600L, HomeConstants.CONGELAR_APOS_MS)
        assertEquals(120_000L, HomeConstants.CAMPAINHA_FUNDO_MS)
    }
}
