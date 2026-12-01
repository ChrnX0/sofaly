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

class HomeCruzModoTest {
    /**
     * O #754 pôs `silencioso` entre `fileiras` e o setter dela: o setter passou a ser do `silencioso` e o tique de 1 min
     * refazia o modo (cards pulando), enquanto trocar para Fileiras deixava de reaplicar o modo. A linha seguinte a
     * `var fileiras` tem que ser o setter que reaplica o modo; `silencioso` não tem setter.
     */
    @Test fun fileirasReaplicaOModoESilenciosoNao() {
        val l = CodeSource.file("HomeCruz.kt").readLines()
        val i = l.indexOfFirst { it.trim() == "var fileiras = false" }
        org.junit.Assert.assertTrue("var fileiras sumiu", i >= 0)
        org.junit.Assert.assertTrue(l[i + 1], l[i + 1].trim().startsWith("set(v)") && "aplicarModo()" in l[i + 1])
        val j = l.indexOfFirst { it.trim() == "var silencioso = false" }
        org.junit.Assert.assertTrue("var silencioso sumiu", j >= 0)
        org.junit.Assert.assertFalse(l[j + 1], l[j + 1].trim().startsWith("set("))
    }
}

class TiqueDoMinutoTest {
    @Test fun tiqueCaiLogoDepoisDaViradaDoMinuto() {
        assertEquals(60_200L, MainActivity.ateAViradaDoMinuto(120_000L))
        assertEquals(200L + 1L, MainActivity.ateAViradaDoMinuto(179_999L))
        assertEquals(46_200L, MainActivity.ateAViradaDoMinuto(14_000L))
    }
}
