package br.paulo.tvlauncher

import br.paulo.tvlauncher.mcp.McpExtras
import br.paulo.tvlauncher.mcp.McpProtocolo
import br.paulo.tvlauncher.settings.Extras
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "Ver a tela pelo Claude" (checklist 576): a ferramenta ver_tela do MCP só funciona com a opção ligada, e mesmo
 * ligada, sem o serviço de acessibilidade a TV diz o motivo, não mostra nada nem avisa "o Claude olhou a tela".
 * Não verificado: a foto e o texto da tela de verdade numa TV, e o aviso "o Claude olhou" desenhado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class VerTelaPeloClaudeTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val avisos = ArrayList<String>()
    private var antes: TvNotice.Display? = null

    @Before fun prepara() {
        antes = TvNotice.display
        TvNotice.display = object : TvNotice.Display {
            override fun show(ctx: android.content.Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
                              image: android.graphics.Bitmap?, icon: android.graphics.drawable.Drawable?, history: Boolean,
                              priority: br.paulo.tvlauncher.alarm.NaoPerturbe.Tipo, seenId: String?): TvNotice.Result { avisos += text; return TvNotice.Result.SHOWN }
            override fun quick(ctx: android.content.Context, title: String, text: String, seconds: Int) { avisos += text }
        }
        Extras.definir(ctx, Extras.Chave.VER_TELA, false)
    }

    @After fun limpa() { TvNotice.display = antes; Extras.definir(ctx, Extras.Chave.VER_TELA, false) }

    private fun erroDe(): String {
        try { McpExtras.chamar(ctx, "ver_tela", JSONObject()) } catch (e: McpProtocolo.ErroFerramenta) { return e.message ?: "" }
        fail("era para dar erro"); return ""
    }

    @Test fun desligadaPorPadraoERecusaComOCaminhoCerto() {
        assertTrue("ligada só por quem escolheu", !Extras.ligado(ctx, Extras.Chave.VER_TELA))
        val m = erroDe()
        assertTrue(m, "Ver a tela pelo Claude" in m && "desligada" in m)
        assertTrue("nada aparece na TV", avisos.isEmpty())
    }

    @Test fun ligadaSemServicoDeAcessibilidadeDizOMotivoESemAviso() {
        Extras.definir(ctx, Extras.Chave.VER_TELA, true)
        val m = erroDe()
        assertTrue(m, m.isNotBlank() && "desligada na TV" !in m)
        assertTrue("sem tela lida, não avisa que o Claude olhou", avisos.isEmpty())
    }

    @Test fun aFerramentaEstaNaListaELeituraSemConfirmacao() {
        assertTrue(McpExtras.conhece("ver_tela"))
        assertEquals(null, McpExtras.confirmacao("ver_tela"))
    }

    @Test fun textoDaTelaSaiLimpoSemRepetidosELimitado() {
        val j = TextoTela.juntar(listOf("  Início ", "Início", "", "Filmes", "Filmes", "Séries"))
        assertEquals(listOf("Início", "Filmes", "Séries"), j)
        val longo = TextoTela.juntar(List(50) { "x".repeat(300) + it }, max = 1000)
        assertTrue(longo.sumOf { it.length } <= 1000)
    }
}
