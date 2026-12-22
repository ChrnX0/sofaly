package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.observer.SofyAi
import br.paulo.tvlauncher.panel.PanelSofyBudget
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** O teto de gasto recusado (negativo ou ilegível) deixa o teto de antes; "sem teto" só quando se pede 0. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SofyBudgetRefusalTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Test fun painelRecusaEMantemOTeto() {
        SofyAi.setBudgetCents(ctx, 1_500)
        for (bad in listOf<Any>(-1, "-0.5", "vinte", "", JSONObject.NULL)) {
            assertFalse("$bad", PanelSofyBudget.apply(ctx, JSONObject().put("budget_usd", bad)))
            assertEquals("$bad", 1_500L, SofyAi.budgetCents(ctx))
        }
        assertTrue(PanelSofyBudget.apply(ctx, JSONObject()))
        assertEquals(1_500L, SofyAi.budgetCents(ctx))
        assertTrue(PanelSofyBudget.apply(ctx, JSONObject().put("budget_usd", 0)))
        assertEquals(0L, SofyAi.budgetCents(ctx))
    }

    @Test fun negativoNuncaEhGravado() {
        SofyAi.setBudgetCents(ctx, 1_500)
        SofyAi.setBudgetCents(ctx, -1)
        assertEquals(1_500L, SofyAi.budgetCents(ctx))
    }
}
