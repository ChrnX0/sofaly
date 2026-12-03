package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O teto de tempo de uma leitura da árvore de acessibilidade abaixo da API 33 ([RefreshBudget], usado pelo TvAccessibility.Walk). */
class RefreshBudgetTest {
    @Test fun allowsUntilTheLimitThenStaysClosed() {
        var agora = 1_000L
        val gastos = ArrayList<Long>()
        val b = RefreshBudget(3_000L, clock = { agora }, onExhausted = { gastos += it })
        assertTrue(b.allows())
        agora += 2_999
        assertTrue(b.allows())
        assertFalse(b.exhausted)
        agora += 1
        assertFalse(b.allows())
        assertTrue(b.exhausted)
        // Fechou, fica fechado (mesmo que o relógio voltasse) e o aviso sai uma vez só, com o tempo gasto.
        agora = 1_000L
        assertFalse(b.allows())
        assertFalse(b.allows())
        assertEquals(listOf(3_000L), gastos)
    }

    @Test fun countsFromCreation() {
        var agora = 0L
        val b = RefreshBudget(500L, clock = { agora })
        agora = 10_000L   // um nó travado antes do primeiro pedido: o tempo dele conta
        assertFalse(b.allows())
    }

    @Test fun defaultIsThreeSeconds() {
        assertEquals(3_000L, RefreshBudget().limitMs)
        assertTrue(RefreshBudget().allows())
    }
}
