package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.home.ProgressRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProgressRulesTest {
    @Test fun fracaoSemDuracaoNaoExiste() {
        assertNull(ProgressRules.fraction(10, 0))
        assertEquals(0.25f, ProgressRules.fraction(25, 100))
        assertEquals(1f, ProgressRules.fraction(200, 100))
    }

    @Test fun barraETextoUsamOMesmoLimiar() {
        // 1% exato: o texto diz "1%" e a barra aparece (antes a barra da barra única sumia aqui)
        assertEquals(0.01f, ProgressRules.shown(0.01f))
        assertEquals("1%", CruzLogica.andamento(null, 0.01f, null))
        // começo e fim: nem barra nem "%"
        for (p in listOf(0f, 0.009f, 0.995f, 1f)) {
            assertNull(ProgressRules.shown(p))
            assertEquals("", CruzLogica.andamento(null, p, null))
        }
    }
}
