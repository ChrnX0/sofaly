package br.paulo.tvlauncher.telas

import android.content.DialogInterface
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.CenasActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.mcp.PedidoIa
import br.paulo.tvlauncher.network.Cenas
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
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
 * Tela "Cenas" (checklist 54), sem TV (04/12/2026), com o controle:
 * - sem cena: diz que não há e oferece as prontas (Dormir, Novela, Jogo), a Dormir como primeira linha;
 * - OK numa pronta que não pede canal (Dormir) cria a cena, que aparece em cima, com o que ela faz;
 * - a que pede canal (Novela) pergunta o nome do canal antes, e a cena guarda esse canal;
 * - OK numa cena criada roda pelo mesmo caminho do link (PedidoIa, origem "tela") e fecha a tela.
 * O efeito das ações (timer de sono, canal abrindo) é de outras telas e só se vê na TV. O foco inicial não é medido:
 * no Robolectric o requestFocus do onCreate (antes de a janela existir) não vale e o foco cai na rolagem; na TV não verifiquei.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class CenasTelaFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
    }

    private fun abrir(): CenasActivity {
        val a = Robolectric.buildActivity(CenasActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        return a
    }

    /** Os apps são lidos no fundo (comApps): espera a volta à thread da tela. */
    private fun esperarCena() = repeat(100) { if (Cenas.lista(app).isEmpty()) { Thread.sleep(50); ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS) } }

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** As linhas focáveis (cenas e prontas), pelo título (a 1ª linha do texto). */
    private fun linhas(a: CenasActivity): Map<String, TextView> =
        textos(a.window.decorView).filter { it.isFocusable }.associateBy { it.text.toString().substringBefore("\n") }

    @Test fun semCenaOfereceAsProntasECriaADormir() {
        assertTrue(Cenas.lista(app).isEmpty())
        val a = abrir()
        val todos = textos(a.window.decorView).map { it.text.toString() }
        assertTrue("diz que não há cena", app.getString(R.string.cenas_vazio) in todos)
        assertTrue("seção das prontas", todos.any { it.equals(app.getString(R.string.cpr_secao), ignoreCase = true) })
        val l = linhas(a)
        val dormir = app.getString(R.string.cpr_dormir)
        // Desde 15/12/2026 a tela também tem "Criar cena…" e "Ajustar no celular" (TV primeiro, celular dentro).
        assertEquals("as 3 prontas + criar + celular", setOf(dormir, app.getString(R.string.cpr_novela), app.getString(R.string.cpr_jogo),
            app.getString(R.string.tvm_cena_criar), app.getString(R.string.cfg_no_celular)), l.keys)
        assertEquals("a primeira linha do controle", dormir, textos(a.window.decorView).first { it.isFocusable }.text.toString().substringBefore("\n"))
        assertTrue("diz o que faz", l.getValue(dormir).text.toString().contains(app.getString(R.string.cpr_dormir_det)))

        l.getValue(dormir).performClick()
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        esperarCena()
        assertEquals("a cena foi criada", listOf(dormir), Cenas.lista(app).map { it.nome })
        // A tela se refaz: a nova em cima, a pronta sai da seção.
        val b = abrir()
        val l2 = textos(b.window.decorView).filter { it.isFocusable }
        assertEquals("a nova em cima", dormir, l2.first().text.toString().substringBefore("\n"))
        assertTrue("só sobraram as outras", l2.drop(1).none { it.text.toString().substringBefore("\n") == dormir })
        assertTrue("e não diz mais que está vazia", textos(b.window.decorView).none { it.text.toString() == app.getString(R.string.cenas_vazio) })
    }

    @Test fun aNovelaPerguntaOCanal() {
        val a = abrir()
        val novela = app.getString(R.string.cpr_novela)
        linhas(a).getValue(novela).performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val d = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        assertTrue(d.isShowing)
        val campo = textos(d.window!!.decorView).filterIsInstance<EditText>().single()
        campo.setText("Globo")
        d.getButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        esperarCena()
        val c = Cenas.lista(app).single()
        assertEquals(novela, c.nome)
        assertTrue("a cena guarda o canal: ${c.acoes}", c.acoes.contains("Globo"))
    }

    @Test fun okNumaCenaRodaEFecha() {
        val a0 = abrir()
        linhas(a0).getValue(app.getString(R.string.cpr_dormir)).performClick()
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        esperarCena()
        val a = abrir()
        val nome = app.getString(R.string.cpr_dormir)
        val antes = PedidoIa.ultimo()
        linhas(a).getValue(nome).performClick()
        assertTrue("fecha a tela", a.isFinishing)
        var p = PedidoIa.ultimo()
        repeat(50) { if (p === antes) { Thread.sleep(50); ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS); p = PedidoIa.ultimo() } }
        assertNotNull(p)
        assertTrue("um pedido novo", p !== antes)
        assertEquals("pelo caminho do link, com a origem da tela", "tela", p!!.origem)
        assertTrue(p.frase, p.frase.contains(nome))
    }
}
