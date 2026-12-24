package br.paulo.tvlauncher

import android.app.Application
import br.paulo.tvlauncher.observer.SofyAi
import br.paulo.tvlauncher.observer.SofyRules
import br.paulo.tvlauncher.observer.SofyRulesTv
import br.paulo.tvlauncher.telas.RedeDeTeste
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * O revisor noturno espera a IA responder, e as regras podem mudar nessa espera (24/12/2026): antes, a lista lida no começo
 * era gravada por cima. A IA é de mentira ([RedeDeTeste]); o que acontece "no meio" roda enquanto ela responde.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class SofyRulesWaitTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private var perguntas = 0

    @Before fun prepara() { AppContext.app = ctx }
    @After fun limpa() = RedeDeTeste.desligar()

    private fun regra(id: String) = SofyRules.Rule(id, SofyRules.Kind.FORBIDDEN, "*", "zz$id", why = "teste")

    private fun conferindo(noMeio: () -> Unit) {
        assertTrue(SofyAi.save(ctx, "custom", "https://ia.exemplo", "m1", null))
        RedeDeTeste.ligar { url ->
            if (!url.startsWith("https://ia.exemplo")) null
            else {
                if (url.endsWith("/chat/completions") && perguntas++ == 0) noMeio()
                """{"choices":[{"message":{"content":"{\\"defects\\":[],\\"rules\\":[]}"}}],"data":[]}"""
            }
        }
        SofyRulesTv.onScreen(ctx, "previsao", listOf("Hoje", "23 graus"), 0L)
        assertTrue("a IA não foi perguntada: o teste não provou nada", perguntas > 0)
    }

    @Test fun regraDeOutraCasaQueChegouNaEsperaFica() {
        SofyRulesTv.addFromCommunity(ctx, listOf(regra("a")))
        conferindo { SofyRulesTv.addFromCommunity(ctx, listOf(regra("b"))) }
        assertEquals(setOf("a", "b"), SofyRulesTv.rules(ctx).map { it.id }.toSet())
    }

    @Test fun regraEsquecidaNaEsperaNaoVolta() {
        SofyRulesTv.addFromCommunity(ctx, listOf(regra("a")))
        conferindo { SofyRulesTv.forget(ctx) }
        assertEquals(emptyList<String>(), SofyRulesTv.rules(ctx).map { it.id })
    }
}
