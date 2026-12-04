package br.paulo.tvlauncher.telas

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.mcp.McpAutorizacao
import br.paulo.tvlauncher.mcp.McpServidor
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.panel.MtpNaRede
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.resources.R
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.util.concurrent.TimeUnit

/**
 * Configurações › Acesso remoto, sem TV (checklist 204, 205, 207 e 209; 04/12/2026):
 * - 204 Computadores permitidos: lista os computadores aceitos (MTP pela rede); OK esquece todos, avisa e a linha volta
 *   para "nenhum"; sem nenhum, OK não faz nada;
 * - 205 Acesso pelo Claude: sem PIN do painel não liga e diz por quê; com PIN liga, sobe o servidor MCP e desliga de novo;
 * - 207 Rede Tailscale: chave liga e desliga, grava e o leitor diz o estado;
 * - 209 Logins do Claude: conta os logins de verdade (cadastro OAuth + PKCE) e OK revoga todos.
 * A pergunta "Permitir?" do computador e o túnel subindo (binário do Tailscale) ficam na TV.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class ConfigAcessoRemotoFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        zerarAutorizacaoEmMemoria()
    }

    @After fun limpar() {
        if (McpServidor.ligado(app)) McpServidor.definirLigado(app, false)
        if (TunelTailscale.redeLigada(app)) TunelTailscale.definirRede(app, false)
    }

    /** O McpServidor guarda a McpAutorizacao lida das prefs; o Robolectric troca as prefs a cada teste, então relê. */
    private fun zerarAutorizacaoEmMemoria() {
        McpServidor::class.java.getDeclaredField("auth").apply { isAccessible = true }.set(null, null)
    }

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun linha(v: View, titulo: String): View? {
        if (v.javaClass.simpleName == "LinhaCfg" && textos(v).firstOrNull() == titulo) return v
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { linha(g.getChildAt(it), titulo) } }
    }

    private fun abrir(): ConfigLauncherActivity {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, 5)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return c
    }

    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)
    private fun ConfigLauncherActivity.l(titulo: Int) = linha(window.decorView, s(titulo))!!
    private fun estado(titulo: Int, ligado: Boolean) = "${s(titulo)}: ${s(if (ligado) R.string.cl_ligado else R.string.cl_desligado)}"

    @Test fun computadoresPermitidosListaEEsqueceTodos() {
        // Como o MtpNaRede grava quando a pessoa diz "Permitir" na TV: identificador do computador -> nome dele.
        app.getSharedPreferences("mtp_permitidos", Context.MODE_PRIVATE).edit()
            .putString("pc-1", "NOTEBOOK-SALA").putString("pc-2", "DESKTOP-ESCRITORIO").commit()
        assertEquals(listOf("DESKTOP-ESCRITORIO", "NOTEBOOK-SALA"), MtpNaRede.permitidos(app))
        val c = abrir()
        val l = c.l(R.string.mtp_pcs)
        assertTrue(textos(l).toString(), textos(l).contains("DESKTOP-ESCRITORIO, NOTEBOOK-SALA"))
        l.performClick()
        ShadowLooper.idleMainLooper()
        assertTrue("esqueceu todos", MtpNaRede.permitidos(app).isEmpty())
        assertEquals(s(R.string.mtp_pcs_esquecidos), ShadowToast.getTextOfLatestToast())
        assertTrue(textos(l).contains(s(R.string.mtp_pcs_nenhum)))

        // Sem nenhum, OK não avisa nada.
        ShadowToast.reset()
        l.performClick()
        assertEquals(0, ShadowToast.shownToastCount())
        c.finish()
    }

    @Test fun acessoPeloClaudePedePinELigaODesligaOServidor() {
        assertFalse(PainelArmazem.temPin(app))
        val c = abrir()
        val l = c.l(R.string.cl_acesso_claude)
        assertEquals(estado(R.string.cl_acesso_claude, false), l.contentDescription)
        l.performClick()
        assertFalse("sem PIN não liga", McpServidor.ligado(app))
        assertTrue(textos(l).contains(s(R.string.cl_mcp_pin)))
        c.finish()

        PainelArmazem.definirPin(app, "000000")
        // O Robolectric não dá pasta de bibliotecas nativas; numa vazia o túnel só vê que o binário não está (como na Play em partes).
        org.robolectric.Shadows.shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).applicationInfo!!
            .nativeLibraryDir = java.io.File(app.cacheDir, "lib-vazia").apply { mkdirs() }.path
        val c2 = abrir()
        val l2 = c2.l(R.string.cl_acesso_claude)
        assertTrue(textos(l2).contains(s(R.string.cl_mcp_off)))
        l2.performClick()
        assertTrue(McpServidor.ligado(app))
        assertEquals(estado(R.string.cl_acesso_claude, true), l2.contentDescription)
        assertFalse("o detalhe deixou de dizer desligado", textos(l2).contains(s(R.string.cl_mcp_off)))
        // O servidor local abriu a porta (127.0.0.1:8091) para o túnel encaminhar.
        java.net.Socket("127.0.0.1", br.paulo.tvlauncher.Config.MCP_PORTA).use { assertTrue(it.isConnected) }
        l2.performClick()
        assertFalse(McpServidor.ligado(app))
        assertEquals(estado(R.string.cl_acesso_claude, false), l2.contentDescription)
        assertTrue(textos(l2).contains(s(R.string.cl_mcp_off)))
        c2.finish()
    }

    @Test fun redeTailscaleLigaEDesligaEGrava() {
        assertFalse(TunelTailscale.redeLigada(app))
        val c = abrir()
        val l = c.l(R.string.cl_rede_tailscale)
        assertEquals(estado(R.string.cl_rede_tailscale, false), l.contentDescription)
        l.performClick()
        assertTrue(TunelTailscale.redeLigada(app))
        assertEquals(estado(R.string.cl_rede_tailscale, true), l.contentDescription)
        c.finish()
        val c2 = abrir()
        val l2 = c2.l(R.string.cl_rede_tailscale)
        assertEquals("reabrir mostra o que ficou", estado(R.string.cl_rede_tailscale, true), l2.contentDescription)
        l2.performClick()
        assertFalse(TunelTailscale.redeLigada(app))
        assertEquals(estado(R.string.cl_rede_tailscale, false), l2.contentDescription)
        c2.finish()
    }

    @Test fun loginsDoClaudeContaERevoga() {
        // Dois logins de verdade, pelo mesmo caminho do Claude (cadastro + PKCE), gravados onde o McpServidor lê.
        val prefs = app.getSharedPreferences("mcp_seguro", Context.MODE_PRIVATE)
        val a = McpAutorizacao({ System.currentTimeMillis() }, null, { prefs.edit().putString("estado", it).commit() })
        val volta = "https://claude.ai/api/mcp/auth_callback"
        val verifier = "a".repeat(50)
        val desafio = McpAutorizacao.desafioS256(verifier)
        repeat(2) {
            val cliente = a.registrar(JSONObject().put("redirect_uris", JSONArray(listOf(volta))).put("client_name", "Claude"))
                .getString("client_id")
            a.conferirPedido(cliente, volta, "code", desafio, "S256")
            a.trocarCodigo(a.criarCodigo(cliente, volta, desafio), cliente, volta, verifier)
        }
        assertEquals(2, McpServidor.logins(app))

        val c = abrir()
        val l = c.l(R.string.cl_logins)
        assertTrue(textos(l).toString(), textos(l).contains(s(R.string.cl_ativos, 2)))
        l.performClick()
        assertEquals(0, McpServidor.logins(app))
        assertTrue(textos(l).contains(s(R.string.cl_ativos, 0)))
        assertTrue(textos(l).contains(s(R.string.cl_revogados)))
        c.finish()

        // A revogação ficou gravada: quem lê do zero também vê zero.
        zerarAutorizacaoEmMemoria()
        assertEquals(0, McpServidor.logins(app))
    }
}
