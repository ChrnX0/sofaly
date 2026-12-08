package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.HomeConstants
import br.paulo.tvlauncher.home.IslandColors
import org.junit.Assert.assertEquals
import org.junit.Test

/** A pílula da hora da Moldura (no :ui) e a Ilha da HOME (MainActivity, no :app) usam o mesmo ponto calmo. */
class IslandColorsTest {
    @Test fun pontoCalmoIgualAoDaHome() {
        assertEquals(HomeConstants.ILHA_PONTO_CALMO, IslandColors.CALM_DOT)
    }
}
