package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.HomeConstants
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
     * O #754 pôs um setter no campo `silencioso`: o tique de 1 min passou a refazer o modo (cards pulando). `silencioso` é
     * um campo simples, sem setter. (Desde 01/12/2026 a HOME é só a barra única e o campo de modo `faixa` não existe mais.)
     */
    @Test fun silenciosoNaoTemSetter() {
        val l = CodeSource.file("HomeCruz.kt").readLines()
        val j = l.indexOfFirst { it.trim() == "var silencioso = false" }
        org.junit.Assert.assertTrue("var silencioso sumiu", j >= 0)
        org.junit.Assert.assertFalse(l[j + 1], l[j + 1].trim().startsWith("set("))
        org.junit.Assert.assertFalse("o modo faixa não existe mais", l.any { it.trim().startsWith("var faixa") })
    }
}

class TiqueDoMinutoTest {
    @Test fun tiqueCaiLogoDepoisDaViradaDoMinuto() {
        assertEquals(60_200L, HomeConstants.ateAViradaDoMinuto(120_000L))
        assertEquals(200L + 1L, HomeConstants.ateAViradaDoMinuto(179_999L))
        assertEquals(46_200L, HomeConstants.ateAViradaDoMinuto(14_000L))
    }
}

class IlhaTransicaoTest {
    /**
     * Transições sobrepostas na faixa da ilha deixavam a pílula larga e vazia (Revisão, Sala v481128, 01/12/2026): toda
     * transição da ilha passa por `transicaoNaIlha`, que encerra a anterior e refaz a medida no fim.
     */
    @Test fun toda_transicao_da_ilha_passa_pelo_funil() {
        // A Ilha está em quatro arquivos (refatoração G, 08/12/2026): o funil vale para todos.
        val l = listOf("HomeIsland.kt", "HomeIslandDrawer.kt", "HomeIslandDrawerChips.kt", "HomeIslandUpdate.kt", "HomeIslandWings.kt", "HomeIslandSignals.kt", "HomeIslandWingParts.kt", "HomeIslandGrow.kt").flatMap { CodeSource.file(it).readLines() }
        val diretas = l.withIndex().filter { "beginDelayedTransition(" in it.value }.map { it.index }
        org.junit.Assert.assertEquals("só o funil chama beginDelayedTransition: ${diretas.map { l[it].trim() }}", 1, diretas.size)
        val funil = l.indexOfFirst { "fun MainActivity.transicaoNaIlha(" in it }
        org.junit.Assert.assertTrue("o funil sumiu", funil in 0 until diretas[0])
        org.junit.Assert.assertTrue("o funil encerra a transição anterior", l.subList(funil, diretas[0]).any { "endTransitions(" in it })
    }
}
