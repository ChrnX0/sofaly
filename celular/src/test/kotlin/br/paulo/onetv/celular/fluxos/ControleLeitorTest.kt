package br.paulo.onetv.celular.fluxos

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import br.paulo.onetv.celular.ControleActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.Tvs
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * O controle remoto do celular para quem usa leitor de tela (Sofy, 09/12/2026). Com o TalkBack ligado o deslizar e o
 * segurar da área do meio não chegam ao app: sem ações do leitor, a área virava um cartão mudo. Aqui o teste usa a
 * ControleActivity de verdade contra a [TvFalsa] e confere que (1) a área oferece "Selecionar", "Menu" e as 4 setas
 * como ações e (2) cada ação manda a mesma tecla do gesto à TV. Também confere que todo controle clicável da tela
 * tem nome falado que não é só símbolo.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ControleLeitorTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun s(id: Int) = app.getString(id)
    private var tvFalsa: TvFalsa? = null

    @Before fun preparar() { FakeKeystore.install() }

    @After fun parar() {
        TvFalsa.drenar()
        tvFalsa?.parar()
    }

    private fun abrir(): ControleActivity {
        val f = TvFalsa().also { tvFalsa = it }
        f.responder("/api/estado", """{"logado":true,"aparelho":"Sala"}""")
        f.responder("/api/tela/tecla", """{"ok":true}""")
        val tv = Pareamento.Tv("Sala", "127.0.0.1", f.fp, "", "aaaa0001", "").also { Tvs.guardar(app, it) }
        return Robolectric.buildActivity(ControleActivity::class.java,
            Intent(app, ControleActivity::class.java).putExtra(ControleActivity.EXTRA_CHAVE, Pareamento.chave(tv))).setup().get()
    }

    private fun todas(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { todas(v.getChildAt(it)) } else emptyList()

    private fun area(c: Activity): View =
        todas(c.window.decorView).firstOrNull { it.contentDescription?.toString() == s(R.string.cel_ctrl_area) }
            ?: error("sem a área de deslizar")

    private fun teclas() = tvFalsa!!.pedidos.filter { it.caminho == "/api/tela/tecla" }.map { JSONObject(it.corpo).getString("tecla") }

    private fun acoes(v: View): Map<Int, String> =
        v.createAccessibilityNodeInfo().actionList.associate { it.id to it.label?.toString().orEmpty() }

    @Test fun areaDeDeslizar_oferecePapelDeBotaoEAcoesParaOLeitor() {
        val c = abrir()
        val a = area(c)
        val info = a.createAccessibilityNodeInfo()
        assertEquals("a área tem de se anunciar como botão", "android.widget.Button", info.className.toString())
        val rotulos = acoes(a)
        assertEquals(s(R.string.cel_ctrl_selecionar), rotulos[AccessibilityNodeInfo.ACTION_CLICK])
        assertEquals(s(R.string.cel_ctrl_menu), rotulos[AccessibilityNodeInfo.ACTION_LONG_CLICK])
        for (r in listOf(R.id.acao_area_cima, R.id.acao_area_baixo, R.id.acao_area_esquerda, R.id.acao_area_direita))
            assertTrue("falta a ação ${app.resources.getResourceEntryName(r)}: $rotulos", r in rotulos.keys)
        assertEquals(s(R.string.cel_ctrl_esquerda), rotulos[R.id.acao_area_esquerda])
    }

    @Test fun cadaAcaoDaAreaMandaAMesmaTeclaDoGesto() {
        val c = abrir()
        val a = area(c)
        val esperado = listOf(
            AccessibilityNodeInfo.ACTION_CLICK to "ok",
            AccessibilityNodeInfo.ACTION_LONG_CLICK to "menu",
            R.id.acao_area_cima to "cima",
            R.id.acao_area_baixo to "baixo",
            R.id.acao_area_esquerda to "esquerda",
            R.id.acao_area_direita to "direita")
        for ((i, par) in esperado.withIndex()) {
            assertTrue("a ação ${par.second} não foi aceita", a.performAccessibilityAction(par.first, null))
            assertTrue("a tecla ${par.second} não chegou à TV: ${teclas()}", TvFalsa.esperar { teclas().size >= i + 1 })
        }
        assertEquals(esperado.map { it.second }, teclas())
    }

    @Test fun todoControleClicavelTemNomeFaladoQueNaoESoSimbolo() {
        val c = abrir()
        val ruins = todas(c.window.decorView).filter { it.isClickable && it.visibility == View.VISIBLE }.mapNotNull { v ->
            val nome = (v.contentDescription?.toString()
                ?: (v as? TextView)?.text?.toString()
                ?: todas(v).filterIsInstance<TextView>().joinToString(" ") { it.text })
            val letras = nome.count { it.isLetterOrDigit() }
            if (letras == 0) "sem nome falado: '${nome}' (${v.javaClass.simpleName})" else null
        }
        assertTrue("controles sem nome para o leitor de tela: $ruins", ruins.isEmpty())
    }
}
