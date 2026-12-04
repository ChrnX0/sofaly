package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.alarm.NoiteCasa
import br.paulo.tvlauncher.mcp.McpPoder
import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.settings.Extras
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Defeito da Revisão (checklist 261, 04/12/2026): com o Não perturbe segurando um aviso no meio do filme (TV acesa),
 * o aviso_na_tv do MCP respondia "a TV está dormindo". Agora o AvisoTv devolve SEGURADO (TvNotice.Result.HELD) e a
 * resposta diz que o Não perturbe segurou o aviso. Caminho real: McpPoder.chamar -> TvNotice -> AvisoTv.comoTvNotice
 * -> NaoPerturbeTv.segurar; só a "madrugada" é desligada (início = fim) para não depender da hora.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class NaoPerturbeAvisoMcpTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private var antes: TvNotice.Display? = null

    @Before fun prepara() {
        antes = TvNotice.display
        TvNotice.display = AvisoTv.comoTvNotice
        ConfirmacoesTv.definir(ctx, Confirmacoes.Regras(modos = mapOf(Confirmacoes.Acao.MCP_ACOES to Confirmacoes.Modo.PERMITIR)))
        Extras.definir(ctx, Extras.Chave.NAO_PERTURBE, true)
        Extras.definirNumero(ctx, NoiteCasa.CHAVE_INICIO, 0)
        Extras.definirNumero(ctx, NoiteCasa.CHAVE_FIM, 0)
        ctx.getSharedPreferences("nao_perturbe", Context.MODE_PRIVATE).edit().clear().commit()
        JanelaNaFrente.apareceu("com.exemplo.outro")
    }

    @After fun limpa() {
        TvNotice.display = antes
        Extras.definir(ctx, Extras.Chave.NAO_PERTURBE, false)
        ctx.getSharedPreferences("nao_perturbe", Context.MODE_PRIVATE).edit().clear().commit()
        JanelaNaFrente.apareceu("com.exemplo.outro")
    }

    /** O MCP roda fora da thread da tela (ConfirmacoesTv.permitir recusa a principal). */
    private fun avisoPeloMcp(texto: String): Result<String> {
        var r: Result<String>? = null
        val t = Thread { r = runCatching { McpPoder.chamar(ctx, "aviso_na_tv", JSONObject().put("texto", texto)) } }
        t.start(); t.join(10_000)
        return r ?: Result.failure(AssertionError("o aviso_na_tv não respondeu em 10 s"))
    }

    @Test fun naoPerturbeSegurandoRespondeQueFoiSeguradoENaoQueATvDorme() {
        JanelaNaFrente.apareceu("com.netflix.ninja")   // filme na frente, tela acesa
        val resposta = avisoPeloMcp("O jantar está pronto").getOrThrow()
        assertTrue("resposta: $resposta", resposta.contains("Não perturbe segurou o aviso"))
        assertFalse("resposta: $resposta", resposta.contains("dormindo"))
        val fila = ctx.getSharedPreferences("nao_perturbe", Context.MODE_PRIVATE).getString("fila", null)
        assertEquals("o aviso está na fila do resumo", 1, NaoPerturbe.ler(fila).size)
    }

    @Test fun oResultadoDoHookEHeld() {
        JanelaNaFrente.apareceu("com.netflix.ninja")
        assertEquals(TvNotice.Result.HELD, TvNotice.show(ctx, "Recado", "texto", 10, sound = false, keepIfScreenOff = true))
        assertEquals("aviso passageiro segurado continua descartado (só na central)",
            TvNotice.Result.DROPPED, TvNotice.show(ctx, "Chuva", "texto", 10, sound = false, keepIfScreenOff = false))
    }

    @Test fun semFilmeOAvisoNaoESegurado() {
        // Sem o serviço de acessibilidade no teste: o aviso passa do Não perturbe e para no erro de sempre.
        val r = avisoPeloMcp("O jantar está pronto")
        assertTrue(r.isFailure)
        assertTrue(r.exceptionOrNull()?.message.orEmpty(), r.exceptionOrNull()?.message.orEmpty().contains("acessibilidade"))
    }
}
