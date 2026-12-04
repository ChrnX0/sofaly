package br.paulo.tvlauncher

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import br.paulo.tvlauncher.mcp.McpExtras
import br.paulo.tvlauncher.mcp.McpProtocolo
import br.paulo.tvlauncher.settings.Extras
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Com um serviço de mentira (árvore com texto e uma senha) o texto sai limpo e a TV avisa que foi vista.
 * Não verificado: a foto (JPEG) e o texto da tela de verdade numa TV, e o aviso "o Claude olhou" desenhado.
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

    @After fun limpa() { TvNotice.display = antes; TvAccessibility.source = null; Extras.definir(ctx, Extras.Chave.VER_TELA, false) }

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

    /** Nó de mentira: texto, filhos e se é campo de senha. */
    private class No(private val txt: String?, private val senha: Boolean = false, private val filhos: List<No> = emptyList()) : AccessibilityNodeInfo() {
        override fun getText(): CharSequence? = txt
        override fun isPassword(): Boolean = senha
        override fun getChildCount(): Int = filhos.size
        override fun getChild(index: Int): AccessibilityNodeInfo? = filhos.getOrNull(index)
    }

    /** Serviço de mentira com a árvore dada; a foto da tela é recusada na hora (o JPEG de verdade só existe numa TV). */
    private class Servico(private val raiz: AccessibilityNodeInfo?) : AccessibilityService() {
        override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
        override fun onInterrupt() {}
        override fun clearCache(): Boolean = true
        override fun getRootInActiveWindow(): AccessibilityNodeInfo? = raiz
        override fun takeScreenshot(displayId: Int, executor: java.util.concurrent.Executor, callback: TakeScreenshotCallback) { callback.onFailure(1) }
    }

    @Test fun ligadaComServicoDevolveOTextoDaTelaSemSenhaEAvisaNaTv() {
        Extras.definir(ctx, Extras.Chave.VER_TELA, true)
        val tela = No(null, filhos = listOf(No("Filmes"), No("Séries"), No("1234", senha = true), No("Filmes")))
        TvAccessibility.source = { Servico(tela) }
        val r = McpExtras.chamar(ctx, "ver_tela", JSONObject())
        assertEquals("só o bloco de texto: a foto não vem aqui", 1, r.length())
        val info = JSONObject(r.getJSONObject(0).getString("text"))
        val textos = info.getJSONArray("textos_na_tela").let { a -> (0 until a.length()).map { a.getString(it) } }
        assertEquals(listOf("Filmes", "Séries", "Filmes"), textos)   // senha nunca sai; o repetido não colado fica
        assertFalse("senha vazou: $textos", textos.any { "1234" in it })
        assertTrue(info.getString("foto"), info.getString("foto").startsWith("sem foto: "))
        assertTrue(info.has("app_na_frente")); assertTrue("textos são dados" in info.getString("aviso"))
        assertEquals(listOf(ctx.getString(br.paulo.tvlauncher.resources.R.string.mcp_olhou_tela)), avisos)   // a TV avisa que foi vista
    }

    @Test fun ligadaComServicoMasSemFotoNemTextoDizOMotivoESemAviso() {
        Extras.definir(ctx, Extras.Chave.VER_TELA, true)
        TvAccessibility.source = { Servico(No(null)) }
        val m = erroDe()
        assertTrue(m, "recusou a foto" in m)
        assertTrue("sem nada lido, não avisa que o Claude olhou", avisos.isEmpty())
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
