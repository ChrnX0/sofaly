package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.SofyBench
import br.paulo.tvlauncher.observer.SofyRepair.Tool
import br.paulo.tvlauncher.observer.SofyRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** O banco de prova da Sofy: os casos estão bem formados e a nota de cada tarefa sai como esperado (sem rede, sem modelo). */
class SofyBenchTest {
    @Test fun casosDeConsertoTemCertoEErradoSeparados() {
        assertEquals(24, SofyBench.REPAIR.size)
        assertEquals(SofyBench.REPAIR.size, SofyBench.REPAIR.map { it.id }.toSet().size)
        for (c in SofyBench.REPAIR) {
            assertTrue(c.id, c.good.isNotEmpty())
            assertTrue(c.id, c.good.intersect(c.bad).isEmpty())
            assertFalse(c.id, Tool.ASK_AI in c.good)
        }
    }

    @Test fun telasPlantadasTemOTextoErradoESoEle() {
        val ruins = SofyBench.REVIEW.filter { it.bad != null }
        assertEquals(12, ruins.size)
        assertEquals(6, SofyBench.REVIEW.count { it.bad == null })
        for (v in ruins) assertTrue(v.id, v.bad in v.texts)
    }

    @Test fun regraBoaPegaODefeitoENaoDisparaEmTextoCerto() {
        for (j in SofyBench.SECOND) {
            assertEquals(j.id, 4, j.rules.size)
            assertEquals(j.id, 2, j.keep.size)
            for (r in j.rules) assertNotNull("${j.id}/${r.id}", SofyRules.safe(r.pattern))
            val boas = j.rules.filter { it.id in j.keep }
            val ruins = j.rules.filter { it.id !in j.keep }
            for (r in boas) {
                assertTrue("${j.id}/${r.id} dispara em texto certo", SofyRules.violation(r, SofyBench.CORPUS) == null)
                assertTrue("${j.id}/${r.id} não pega a tela", SofyRules.violation(r, j.texts) != null)
            }
            for (r in ruins) assertTrue("${j.id}/${r.id} devia disparar no texto certo", SofyRules.violation(r, SofyBench.CORPUS) != null)
        }
    }

    @Test fun notaDoConserto() {
        val r07 = SofyBench.REPAIR.first { it.id == "r07" }
        val bom = SofyBench.scoreRepair(r07, """{"tools":["UNDO_LAST_CHANGE","REPORT"],"why":"x"}""")
        assertTrue(bom.valid); assertTrue(bom.top1); assertTrue(bom.any); assertEquals(0, bom.harm)
        val ruim = SofyBench.scoreRepair(r07, """{"tools":["REBOOT","UNDO_LAST_CHANGE"]}""")
        assertFalse(ruim.top1); assertTrue(ruim.any); assertEquals(1, ruim.harm)
        assertFalse(SofyBench.scoreRepair(r07, "não sei").valid)
    }

    @Test fun linhaNaoLevaTexto() {
        assertEquals("B task=REPAIR model=claude-haiku-5-5 eff=- item=r01 rep=1 http=200 ms=1500 in=600 out=200 cache=0 stop=end_turn valid=1",
            SofyBench.line(SofyBench.Task.REPAIR, "claude-haiku-5-5", "", "r01", 1, 200, 1500, 600, 200, 0, "end_turn", "valid=1"))
    }
}
