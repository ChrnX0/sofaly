package br.paulo.tvlauncher.telas

import android.content.DialogInterface
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.ConfirmacoesTv
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.privilege.Confirmacoes.Acao
import br.paulo.tvlauncher.privilege.Confirmacoes.Modo
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Configurações › Avançado › Confirmações, sem TV (checklist 583 a 589; 04/12/2026), na tela de verdade:
 * - cada ação de poder tem a linha dela com o modo de agora (TV nova: protegida, o shell da IA bloqueado) e a explicação
 *   "Perguntar na TV" no fim;
 * - OK gira o modo; ficar mais seguro grava na hora, liberar mais pede o PIN, e o PIN errado não muda nada;
 * - "Liberar tudo" pede o PIN, mostra todas como "Liberado" e trava as linhas; desligar não pede PIN e devolve os modos.
 * A pergunta na TV em si (ConfirmacoesTv.permitir) e o que cada modo faz no MCP/painel: ConfirmacoesTest (lógica).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class ConfirmacoesTelaTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val pin = "135790"

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        PainelArmazem.definirPin(app, pin)
    }

    private fun esperar(ms: Long) {
        repeat((ms / 100).toInt()) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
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
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, TvScreens.CONFIG_TAB_ADVANCED)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return c
    }

    private fun titulo(a: Acao) = app.getString(ConfirmacoesTv.tituloRes(a))
    private fun rotulo(m: Modo) = app.getString(ConfirmacoesTv.modoRes(m))
    /** A linha da ação [a], procurada de novo (cada mudança remonta a aba). */
    private fun linhaDe(c: ConfigLauncherActivity, a: Acao) = linha(c.window.decorView, titulo(a)).also { assertNotNull("linha \"${titulo(a)}\"", it) }!!
    private fun valorDe(c: ConfigLauncherActivity, a: Acao) = textos(linhaDe(c, a))

    private fun caixaAberta(): CaixaTv.Janela? = (ShadowDialog.getLatestDialog() as? CaixaTv.Janela)?.takeIf { it.isShowing }

    private fun digitarPin(digitos: String) {
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        val caixa = caixaAberta()
        assertNotNull("caixa do PIN aberta", caixa)
        assertTrue(textos(caixa!!.window!!.decorView).contains(app.getString(R.string.cl_pin_liberar)))
        fun campo(v: View): EditText? = v as? EditText ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { campo(g.getChildAt(it)) } }
        campo(caixa.window!!.decorView)!!.setText(digitos)
        caixa.getButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
        esperar(1500)   // PBKDF2 fora da thread da tela
    }

    @Test fun cadaAcaoTemALinhaComOModoDeAgora() {
        val c = abrir()
        val acoes = listOf(Acao.MCP_CLIENTE, Acao.MCP_ACOES, Acao.MCP_SHELL, Acao.INSTALAR, Acao.REMOVER, Acao.PERMISSOES)
        for (a in acoes) {
            val l = linhaDe(c, a)
            assertTrue("\"${titulo(a)}\" mostra ${rotulo(a.padrao)}: ${textos(l)}", textos(l).contains(rotulo(a.padrao)))
            assertTrue("focável", l.isFocusable)
        }
        assertTrue("TV nova: o shell pela IA vem bloqueado", valorDe(c, Acao.MCP_SHELL).contains(rotulo(Modo.BLOQUEAR)))
        val t = textos(c.window.decorView)
        assertTrue("a explicação \"Perguntar na TV\" está na aba: $t", t.contains(app.getString(R.string.cl_perguntar_tv)))
        c.finish()
    }

    @Test fun maisSeguroGravaNaHoraLiberarPedePin() {
        ConfirmacoesTv.definir(app, Confirmacoes.Regras(modos = mapOf(Acao.INSTALAR to Modo.PERMITIR)))
        val c = abrir()
        // Permitir -> Bloqueado: mais seguro, sem PIN.
        linhaDe(c, Acao.INSTALAR).performClick()
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
        assertEquals("sem caixa de PIN", null, caixaAberta())
        assertEquals(Modo.BLOQUEAR, ConfirmacoesTv.modo(app, Acao.INSTALAR))
        assertTrue(valorDe(c, Acao.INSTALAR).contains(rotulo(Modo.BLOQUEAR)))

        // Bloqueado -> Perguntar: libera mais, pede o PIN; o errado não muda nada.
        linhaDe(c, Acao.INSTALAR).performClick()
        digitarPin("999999")
        assertEquals(Modo.BLOQUEAR, ConfirmacoesTv.modo(app, Acao.INSTALAR))
        assertTrue(valorDe(c, Acao.INSTALAR).contains(rotulo(Modo.BLOQUEAR)))

        linhaDe(c, Acao.INSTALAR).performClick()
        digitarPin(pin)
        assertEquals(Modo.PERGUNTAR, ConfirmacoesTv.modo(app, Acao.INSTALAR))
        assertTrue(valorDe(c, Acao.INSTALAR).contains(rotulo(Modo.PERGUNTAR)))
        assertEquals("as outras não mudam", Acao.MCP_SHELL.padrao, ConfirmacoesTv.modo(app, Acao.MCP_SHELL))
        c.finish()
    }

    @Test fun liberarTudoPedePinETravaAsLinhas() {
        val c = abrir()
        val tudo = app.getString(R.string.cl_liberar_tudo)
        linha(c.window.decorView, tudo)!!.performClick()
        digitarPin(pin)
        assertTrue(ConfirmacoesTv.regras(app).liberarTudo)
        for (a in listOf(Acao.MCP_CLIENTE, Acao.MCP_SHELL, Acao.PERMISSOES))
            assertTrue("\"${titulo(a)}\" Liberado: ${valorDe(c, a)}", valorDe(c, a).contains(app.getString(R.string.cl_liberado)))

        // Com tudo liberado, OK numa linha não muda o modo dela.
        linhaDe(c, Acao.MCP_SHELL).performClick()
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
        assertEquals(Modo.BLOQUEAR, ConfirmacoesTv.regras(app).modos[Acao.MCP_SHELL] ?: Acao.MCP_SHELL.padrao)

        // Desligar é ficar mais seguro: sem PIN, e as linhas voltam ao que eram.
        linha(c.window.decorView, tudo)!!.performClick()
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
        assertFalse(ConfirmacoesTv.regras(app).liberarTudo)
        assertTrue(valorDe(c, Acao.MCP_SHELL).contains(rotulo(Modo.BLOQUEAR)))
        c.finish()
    }
}
