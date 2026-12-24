package br.paulo.onetv.celular.fluxos

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.onetv.celular.AppsActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.PainelActivity
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.Tvs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "Apps da TV" pelo celular (AppsActivity) com uma TV de mentira ([TvFalsa]): lista, e sessão caída (401) leva ao PIN no painel
 * em vez de dizer "só em casa" ou "recusou". NÃO cobre o desenho da tela nem a TV de verdade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class AppsActivityTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun s(id: Int) = app.getString(id)
    private var tv: TvFalsa? = null

    @After fun parar() { TvFalsa.drenar(); tv?.parar() }

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }
    private fun com(a: Activity, t: String) = textos(a.window.decorView).firstOrNull { it.text.toString() == t }
    private fun esperarTexto(a: Activity, t: String) = TvFalsa.esperar(10_000) { com(a, t) != null }

    private fun abrir(config: (TvFalsa) -> Unit): AppsActivity {
        val f = TvFalsa().also { tv = it; config(it) }
        val t = Pareamento.Tv("TV", "127.0.0.1", f.fp, "", "c5".repeat(32), "").also { Tvs.guardar(app, it) }
        return Robolectric.buildActivity(AppsActivity::class.java,
            Intent(app, AppsActivity::class.java).putExtra(AppsActivity.EXTRA_CHAVE, Pareamento.chave(t))).setup().get()
    }

    private fun painelAberto(a: Activity): Intent? = shadowOf(a).nextStartedActivity

    @Test fun sessaoCaidaAoCarregarMandaParaOPinENaoDizSoEmCasa() {
        val a = abrir { it.responder("/api/apps", """{"erro":"entrar"}""", 401) }
        assertTrue("não pediu para entrar", esperarTexto(a, s(R.string.cel_ctrl_entrar)))
        assertEquals(PainelActivity::class.java.name, painelAberto(a)?.component?.className)
        assertEquals(null, com(a, s(R.string.cel_apps_so_em_casa)))
    }

    @Test fun sessaoCaidaAoAbrirUmAppTambemMandaParaOPin() {
        val a = abrir { it.responder("/api/apps", """{"apps":[{"nome":"Foo","pacote":"com.foo","abrivel":true}]}""")
            it.responder("/api/apps/com.foo/abrir", """{"erro":"entrar"}""", 401) }
        assertTrue("a lista não apareceu", esperarTexto(a, "Foo"))
        com(a, "Foo")!!.performClick()
        assertTrue("não pediu para entrar", esperarTexto(a, s(R.string.cel_ctrl_entrar)))
        assertEquals(PainelActivity::class.java.name, painelAberto(a)?.component?.className)
    }

    @Test fun sessaoCaidaDepoisDeSairDaTelaNaoAbreOPinPorCimaDeOutroApp() {
        val a = abrir { it.responder("/api/apps", """{"apps":[{"nome":"Foo","pacote":"com.foo","abrivel":true}]}""")
            it.responder("/api/apps/com.foo/abrir", """{"erro":"entrar"}""", 401) }
        assertTrue("a lista não apareceu", esperarTexto(a, "Foo"))
        com(a, "Foo")!!.performClick()
        a.finish()   // a pessoa apertou Voltar com o pedido no ar
        assertTrue("a TV não recebeu o pedido", TvFalsa.esperar(10_000) { tv!!.pedidos.any { it.caminho.startsWith("/api/apps/com.foo/abrir") } })
        TvFalsa.drenar()
        assertEquals(null, painelAberto(a))
    }

    @Test fun buscaDigitadaSobreviveARotacaoELimitaAListaRecarregada() {
        val f = TvFalsa().also { tv = it; it.responder("/api/apps", """{"apps":[{"nome":"Alfa","pacote":"com.alfa","abrivel":true},{"nome":"Beta","pacote":"com.beta","abrivel":true}]}""") }
        val t = Pareamento.Tv("TV", "127.0.0.1", f.fp, "", "c6".repeat(32), "").also { Tvs.guardar(app, it) }
        val c = Robolectric.buildActivity(AppsActivity::class.java,
            Intent(app, AppsActivity::class.java).putExtra(AppsActivity.EXTRA_CHAVE, Pareamento.chave(t))).setup()
        val a = c.get()
        assertTrue(esperarTexto(a, "Beta"))
        a.findViewById<android.widget.EditText>(R.id.cel_apps_busca).setText("alf")
        assertEquals(null, com(a, "Beta"))
        val estado = android.os.Bundle()
        c.saveInstanceState(estado).pause().stop().destroy()
        val b = Robolectric.buildActivity(AppsActivity::class.java,
            Intent(app, AppsActivity::class.java).putExtra(AppsActivity.EXTRA_CHAVE, Pareamento.chave(t))).setup(estado).get()
        assertTrue("Alfa não voltou", esperarTexto(b, "Alfa"))
        assertEquals("a busca digitada foi ignorada ao recarregar", null, com(b, "Beta"))
    }

    /** Em casa e a TV recusou: não é "só funciona no Wi-Fi de casa". E a TV que sumiu ao abrir um app "não respondeu". */
    @Test fun failureSaysTheRealReason() {
        val a = abrir { it.responder("/api/apps", """{"erro":"x"}""", 500) }
        assertTrue(esperarTexto(a, s(R.string.cel_ctrl_recusou)))
        TvFalsa.drenar(); tv!!.parar()
        val b = abrir { it.responder("/api/apps", """{"apps":[{"nome":"Foo","pacote":"com.foo","abrivel":true}]}""") }
        assertTrue(esperarTexto(b, "Foo"))
        tv!!.parar()
        com(b, "Foo")!!.performClick()
        assertTrue("culpou a TV por recusar", TvFalsa.esperar(20_000) { com(b, s(R.string.cel_ctrl_sem_tv)) != null })
    }
}
