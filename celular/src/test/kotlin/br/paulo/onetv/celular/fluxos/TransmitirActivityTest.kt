package br.paulo.onetv.celular.fluxos

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.TransmitirActivity
import br.paulo.onetv.celular.Tvs
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * "Transmitir para outra TV" pelo celular (TransmitirActivity), de ponta a ponta com uma TV de mentira ([TvFalsa]): lista os
 * aparelhos que a TV achou, manda pelo id (codificado), acompanha o estado até ficar definitivo, deixa parar e diz o motivo
 * quando falha. As regras puras já estão em TransmitirRegrasTest; aqui é a tela e a conversa com a TV.
 * NÃO cobre: a TV de destino de verdade (Chromecast) nem o desenho da tela no celular.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class TransmitirActivityTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)
    private var tv: TvFalsa? = null

    @After fun parar() { TvFalsa.drenar(); tv?.parar() }

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }
    private fun todos(a: Activity) = textos(a.window.decorView)
    private fun com(a: Activity, t: String) = todos(a).firstOrNull { it.text.toString() == t }

    private val aparelhos = """{"aparelhos":[{"id":"uuid a/b","nome":"Quarto","modelo":"Chromecast"},{"id":"x9","nome":"cozinha"},{"id":"","nome":"sem id"}]}"""

    /** Abre a tela com uma TV salva; [noAr] false deixa a TV desligada (nada ouvindo na porta). */
    private fun abrir(noAr: Boolean = true, config: (TvFalsa) -> Unit = {}): TransmitirActivity {
        val fp = if (noAr) TvFalsa().also { tv = it; config(it) }.fp else "00".repeat(32)
        val t = Pareamento.Tv("TV", "127.0.0.1", fp, "", "c4".repeat(32), "").also { Tvs.guardar(app, it) }
        return Robolectric.buildActivity(TransmitirActivity::class.java,
            Intent(app, TransmitirActivity::class.java).putExtra(TransmitirActivity.EXTRA_CHAVE, Pareamento.chave(t))).setup().get()
    }

    private fun esperarTexto(a: Activity, t: String) = TvFalsa.esperar(10_000) { com(a, t) != null }

    @Test fun listaAsTvsEmOrdemSemOuvirQuemNaoTemIdEMandaPeloIdCodificado() {
        val a = abrir { it.responder("/api/cast/aparelhos", aparelhos); it.responder("/api/cast/estado", """{"transmitindo":false}""")
            it.responder("/api/cast/enviar", """{"ok":true}""") }
        assertTrue("os aparelhos não apareceram", esperarTexto(a, "Quarto"))
        val nomes = todos(a).map { it.text.toString() }.filter { it == "Quarto" || it == "cozinha" || it == "sem id" }
        assertEquals("ordem sem caixa, e o sem id some", listOf("cozinha", "Quarto"), nomes)
        // Parada ao abrir: nada transmitindo, sem botão Parar à vista.
        assertEquals(View.GONE, com(a, s(R.string.cel_cast_parar))!!.visibility)
        tv!!.responder("/api/cast/estado", """{"situacao":"tocando","destino":"Quarto"}""")
        com(a, "Quarto")!!.performClick()
        assertTrue("não mostrou que está tocando", esperarTexto(a, s(R.string.cel_cast_tocando, "Quarto")))
        assertTrue(tv!!.pedidos.any { it.metodo == "POST" && it.caminho == "/api/cast/enviar?de=agora&aparelho=uuid+a%2Fb" })
        assertEquals(View.VISIBLE, com(a, s(R.string.cel_cast_parar))!!.visibility)
    }

    @Test fun enviandoContinuaPerguntandoAteTocar() {
        val a = abrir { it.responder("/api/cast/aparelhos", aparelhos); it.responder("/api/cast/estado", """{"transmitindo":false}""")
            it.responder("/api/cast/enviar", """{"ok":true}""") }
        assertTrue(esperarTexto(a, "Quarto"))
        tv!!.responder("/api/cast/estado", """{"situacao":"enviando","destino":"Quarto"}""")
        com(a, "Quarto")!!.performClick()
        assertTrue("sem o aviso de enviando", esperarTexto(a, s(R.string.cel_cast_enviando, "Quarto")))
        tv!!.responder("/api/cast/estado", """{"situacao":"tocando","destino":"Quarto"}""")
        // A pergunta seguinte vem em 2 s: anda o relógio da tela e deixa a conversa de fundo chegar.
        assertTrue("não passou de enviando para tocando", TvFalsa.esperar(10_000) {
            ShadowLooper.idleMainLooper(2_100, TimeUnit.MILLISECONDS); com(a, s(R.string.cel_cast_tocando, "Quarto")) != null })
    }

    @Test fun nadaTocandoNaTvDizOMotivoESemBotaoParar() {
        val a = abrir { it.responder("/api/cast/aparelhos", aparelhos); it.responder("/api/cast/estado", """{"transmitindo":false}""")
            it.responder("/api/cast/enviar", """{"erro":"nada"}""", codigo = 409) }
        assertTrue(esperarTexto(a, "Quarto"))
        com(a, "Quarto")!!.performClick()
        assertTrue(esperarTexto(a, s(R.string.cel_cast_nada)))
        assertEquals(View.GONE, com(a, s(R.string.cel_cast_parar))!!.visibility)
    }

    @Test fun sessaoCaidaAbreOPainelParaOPinEDizParaEntrar() {
        val a = abrir { it.responder("/api/cast/aparelhos", aparelhos); it.responder("/api/cast/estado", """{"transmitindo":false}""")
            it.responder("/api/cast/enviar", """{"erro":"login"}""", codigo = 401) }
        assertTrue(esperarTexto(a, "Quarto"))
        com(a, "Quarto")!!.performClick()
        assertTrue(esperarTexto(a, s(R.string.cel_ctrl_entrar)))
        val aberta = org.robolectric.Shadows.shadowOf(a).nextStartedActivity
        assertEquals(br.paulo.onetv.celular.PainelActivity::class.java.name, aberta?.component?.className)
    }

    @Test fun sessaoCaidaDepoisDeSairDaTelaNaoAbreOPainelDoPin() {
        val a = abrir { it.responder("/api/cast/aparelhos", aparelhos); it.responder("/api/cast/estado", """{"transmitindo":false}""")
            it.responder("/api/cast/enviar", """{"erro":"login"}""", codigo = 401) }
        assertTrue(esperarTexto(a, "Quarto"))
        com(a, "Quarto")!!.performClick()
        a.finish()   // a pessoa apertou Voltar com o envio no ar
        assertTrue("a TV não recebeu o envio", TvFalsa.esperar(10_000) { tv!!.pedidos.any { it.caminho.startsWith("/api/cast/enviar") } })
        TvFalsa.drenar()
        assertEquals(null, org.robolectric.Shadows.shadowOf(a).nextStartedActivity)
    }

    @Test fun falhaDoReceptorAparecePeloNomeDoDestino() {
        val a = abrir { it.responder("/api/cast/aparelhos", aparelhos); it.responder("/api/cast/estado", """{"transmitindo":false}""")
            it.responder("/api/cast/enviar", """{"ok":true}""") }
        assertTrue(esperarTexto(a, "Quarto"))
        tv!!.responder("/api/cast/estado", """{"situacao":"falhou","destino":"Quarto"}""")
        com(a, "Quarto")!!.performClick()
        assertTrue(esperarTexto(a, s(R.string.cel_cast_falhou, "Quarto")))
    }

    @Test fun quedaNoMeioMostraOMotivoEmVezDeFalhaGenerica() {
        val a = abrir { it.responder("/api/cast/aparelhos", aparelhos); it.responder("/api/cast/estado", """{"transmitindo":false}""")
            it.responder("/api/cast/enviar", """{"ok":true}""") }
        assertTrue(esperarTexto(a, "Quarto"))
        tv!!.responder("/api/cast/estado", """{"situacao":"perdeu","destino":"Quarto"}""")
        com(a, "Quarto")!!.performClick()
        assertTrue(esperarTexto(a, s(R.string.cel_cast_perdeu, "Quarto")))
    }

    @Test fun pararAvisaATvEEscondeOBotao() {
        val a = abrir { it.responder("/api/cast/aparelhos", aparelhos); it.responder("/api/cast/estado", """{"situacao":"tocando","destino":"Quarto"}""")
            it.responder("/api/cast/parar", """{"ok":true}""") }
        // Já transmitindo ao abrir: a tela mostra o estado e o Parar.
        assertTrue(esperarTexto(a, s(R.string.cel_cast_tocando, "Quarto")))
        assertEquals(View.VISIBLE, com(a, s(R.string.cel_cast_parar))!!.visibility)
        com(a, s(R.string.cel_cast_parar))!!.performClick()
        assertTrue(esperarTexto(a, s(R.string.cel_cast_parada)))
        assertTrue(tv!!.pedidos.any { it.metodo == "POST" && it.caminho == "/api/cast/parar" })
        assertEquals(View.GONE, com(a, s(R.string.cel_cast_parar))!!.visibility)
    }

    /** Escolher uma TV e tocar logo em "Parar": o "Parar" só sai depois do envio, senão a TV começaria a transmitir depois. */
    @Test fun pararLogoDepoisDeEnviarChegaDepoisDoEnvio() {
        val a = abrir { it.responder("/api/cast/aparelhos", aparelhos); it.responder("/api/cast/estado", """{"situacao":"tocando","destino":"cozinha"}""")
            it.responder("/api/cast/enviar", """{"ok":true}"""); it.responder("/api/cast/parar", """{"ok":true}""") }
        assertTrue(esperarTexto(a, s(R.string.cel_cast_tocando, "cozinha")))
        tv!!.atrasoDe["/api/cast/enviar"] = 1_500
        fun chegou(rota: String) = tv!!.pedidos.any { it.caminho.startsWith("/api/cast/$rota") }
        com(a, "Quarto")!!.performClick()
        com(a, s(R.string.cel_cast_parar))!!.performClick()
        assertTrue("o envio não chegou", TvFalsa.esperar { chegou("enviar") })
        assertFalse("o Parar passou na frente do envio", TvFalsa.esperar(600) { chegou("parar") })
        assertTrue("o Parar não chegou", TvFalsa.esperar(10_000) { chegou("parar") })
        assertTrue(esperarTexto(a, s(R.string.cel_cast_parada)))
    }

    @Test fun semOutrasTvsDizQueNaoAchouEDeixaProcurarDeNovo() {
        val a = abrir { it.responder("/api/cast/aparelhos", """{"aparelhos":[]}"""); it.responder("/api/cast/estado", """{"transmitindo":false}""") }
        assertTrue(esperarTexto(a, s(R.string.cel_cast_nenhuma)))
        val denovo = com(a, s(R.string.cel_cast_de_novo))!!
        assertEquals(View.VISIBLE, denovo.visibility)
        val antes = tv!!.pedidos.count { it.caminho == "/api/cast/aparelhos" }
        denovo.performClick()
        assertTrue("não procurou de novo", TvFalsa.esperar { tv!!.pedidos.count { it.caminho == "/api/cast/aparelhos" } > antes })
    }

    @Test fun tvDesligadaDizSemSinalENaoMostraBotaoParar() {
        val a = abrir(noAr = false)
        assertTrue(esperarTexto(a, s(R.string.cel_cast_sem_sinal)))
        assertFalse(com(a, s(R.string.cel_cast_parar))!!.visibility == View.VISIBLE)
    }

    /** Parar enquanto a tela procura as TVs cancela a procura: o "Procurar de novo" volta, senão a tela fica vazia. */
    @Test fun stoppingDuringTheSearchLeavesAWayToSearchAgain() {
        val a = abrir { it.responder("/api/cast/aparelhos", aparelhos); it.responder("/api/cast/estado", """{"situacao":"tocando","destino":"Quarto"}""")
            it.responder("/api/cast/parar", """{"ok":true}""") }
        assertTrue(esperarTexto(a, s(R.string.cel_cast_tocando, "Quarto")))
        tv!!.atrasoDe["/api/cast/aparelhos"] = 1_500
        com(a, s(R.string.cel_cast_de_novo))!!.performClick()
        com(a, s(R.string.cel_cast_parar))!!.performClick()
        assertTrue(esperarTexto(a, s(R.string.cel_cast_parada)))
        assertEquals("sem TVs na lista e sem procurar de novo", View.VISIBLE, com(a, s(R.string.cel_cast_de_novo))!!.visibility)
    }
}
