package br.paulo.tvlauncher.telas

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.mcp.McpExtras
import br.paulo.tvlauncher.mcp.McpProtocolo
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PainelExtras
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * As duas chaves da TV em Configurações › Acesso remoto › Mais opções, sem TV (checklist 252/575 e 253/576; 04/12/2026).
 * O caminho do link (RecadoLinkFluxoTest) e a ferramenta ver_tela (VerTelaPeloClaudeTest) já tinham teste; faltava a
 * chave da TV de verdade ligar e desligar o que eles fazem:
 * - com PIN do painel, OK na chave pede o PIN; PIN errado não liga; o certo liga (e vale 2 min, sem pedir de novo);
 * - Recado por link ligado na TV: o POST do Home Assistant mostra o aviso (200); desligado na TV: 404;
 * - Ver a tela pelo Claude ligado na TV: o ver_tela passa da trava (cai no motivo seguinte, sem acessibilidade);
 *   desligado: recusa citando a opção.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class RecadoEVerTelaChavesTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val avisos = ArrayList<Pair<String, String>>()
    private var antes: TvNotice.Display? = null

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        antes = TvNotice.display
        TvNotice.display = object : TvNotice.Display {
            override fun show(ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
                              image: Bitmap?, icon: Drawable?, history: Boolean, priority: NaoPerturbe.Tipo, seenId: String?): TvNotice.Result {
                avisos += title to text; return TvNotice.Result.SHOWN
            }
            override fun quick(ctx: Context, title: String, text: String, seconds: Int) {}
        }
        PainelArmazem.definirPin(app, "000000")
    }

    @After fun limpar() { TvNotice.display = antes }

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun linha(v: View, titulo: String): View? {
        if (v.javaClass.simpleName == "LinhaCfg" && textos(v).firstOrNull() == titulo) return v
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { linha(g.getChildAt(it), titulo) } }
    }

    private fun campo(v: View): EditText? = v as? EditText
        ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { campo(g.getChildAt(it)) } }

    private fun esperar(oQue: String, cond: () -> Boolean) {
        val ate = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < ate) {
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
            if (cond()) return
            Thread.sleep(50)
        }
        throw AssertionError("não chegou: $oQue")
    }

    private fun titulo(k: Extras.Chave) = Extras.titleAndDetail(Extras.label(app, k)).first
    private fun estado(k: Extras.Chave, ligado: Boolean) =
        "${titulo(k)}: ${app.getString(if (ligado) R.string.cl_ligado else R.string.cl_desligado)}"

    private fun abrir(): ConfigLauncherActivity {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, 5)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return c
    }

    /** Digita o PIN na caixa que a chave abriu e aperta OK. */
    private fun digitarPin(pin: String) {
        val d = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        assertTrue("a caixa do PIN abriu", d.isShowing)
        campo(d.window!!.decorView)!!.setText(pin)
        d.getButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
    }

    private fun recado(token: String) = PainelExtras.recadoPorLink(app, "POST", token,
        """{"title":"Campainha","message":"Tem alguém na porta"}""", "192.168.0.9").first

    private fun verTela(): String =
        try { McpExtras.chamar(app, "ver_tela", JSONObject()); "" } catch (e: McpProtocolo.ErroFerramenta) { e.message ?: "" }

    @Test fun chavesDaTvComPinLigamEDesligamORecadoEOVerTela() {
        val token = PainelExtras.novoLinkRecado(app)
        assertEquals("desligado de fábrica", 404, recado(token))
        assertTrue(verTela().contains("desligada"))

        val c = abrir()
        val lRecado = linha(c.window.decorView, titulo(Extras.Chave.RECADO_LINK))!!
        val lTela = linha(c.window.decorView, titulo(Extras.Chave.VER_TELA))!!
        assertEquals(estado(Extras.Chave.RECADO_LINK, false), lRecado.contentDescription)

        // PIN errado: nada muda.
        lRecado.performClick(); digitarPin("123456")
        Thread.sleep(300); esperar("a conferência do PIN") { ShadowDialog.getLatestDialog()?.isShowing != true }
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertFalse(Extras.ligado(app, Extras.Chave.RECADO_LINK))
        assertEquals(estado(Extras.Chave.RECADO_LINK, false), lRecado.contentDescription)

        // PIN certo: liga, e o Home Assistant passa a mostrar o recado.
        lRecado.performClick(); digitarPin("000000")
        esperar("ligar o recado") { Extras.ligado(app, Extras.Chave.RECADO_LINK) }
        assertEquals(estado(Extras.Chave.RECADO_LINK, true), lRecado.contentDescription)
        assertEquals(200, recado(token))
        assertEquals("Campainha" to "Tem alguém na porta", avisos.last())

        // O PIN vale 2 min nesta tela: a outra chave liga sem perguntar de novo.
        val caixas = ShadowDialog.getShownDialogs().size
        lTela.performClick()
        assertEquals("não pediu o PIN outra vez", caixas, ShadowDialog.getShownDialogs().size)
        assertTrue(Extras.ligado(app, Extras.Chave.VER_TELA))
        assertEquals(estado(Extras.Chave.VER_TELA, true), lTela.contentDescription)
        val motivo = verTela()
        assertFalse("passou da trava da opção: $motivo", motivo.contains("desligada"))

        // Desligar pela TV corta os dois.
        lRecado.performClick(); lTela.performClick()
        assertFalse(Extras.ligado(app, Extras.Chave.RECADO_LINK))
        PainelExtras::class.java.getDeclaredField("ultimoRecadoLink").apply { isAccessible = true }.setLong(null, 0L)
        assertEquals(404, recado(token))
        assertTrue(verTela().contains("desligada"))
        c.finish()
    }
}
