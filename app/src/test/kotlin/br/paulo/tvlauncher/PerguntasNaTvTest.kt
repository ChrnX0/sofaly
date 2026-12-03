package br.paulo.tvlauncher

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.tvlauncher.mcp.PedidoIa
import br.paulo.tvlauncher.mcp.PedidoPendente
import br.paulo.tvlauncher.resources.R
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * Checklist da Sofy e do Assistente (itens 112 e 113, 03/12/2026): o que as duas perguntas da TV prometem, rodando sem a TV.
 *  - "Pergunta na TV" (PerguntaTvActivity): o foco começa no seguro (Negar), VOLTAR nega, e numa pergunta "só controle" o
 *    clique sem a tecla OK de um controle de verdade NÃO permite (a pergunta segue aberta e a resposta não sai).
 *  - "Confirmar pedido da IA" (ConfirmarIaActivity, aceite tardio): o foco começa em "Não", VOLTAR fecha sem aceitar nada.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class PerguntasNaTvTest {
    private val abertas = mutableListOf<ActivityController<*>>()

    @After fun limpar() {
        abertas.forEach { runCatching { it.pause().stop().destroy() } }
        abertas.clear()
        ShadowLooper.idleMainLooper()   // um post atrasado de um teste não pode cair no setup do seguinte
    }

    private fun <T : Activity> abrir(c: Class<T>, i: Intent? = null): T {
        val ctl = if (i == null) Robolectric.buildActivity(c) else Robolectric.buildActivity(c, i)
        abertas += ctl
        return ctl.setup().get()
    }

    private fun textos(v: View, saida: MutableList<TextView> = mutableListOf()): List<TextView> {
        if (v is TextView) saida += v
        if (v is ViewGroup) for (i in 0 until v.childCount) textos(v.getChildAt(i), saida)
        return saida
    }

    private fun botao(a: Activity, texto: String): TextView =
        textos(a.window.decorView).first { it.text.toString() == texto && it.isClickable }

    /** Pergunta a pergunta "Permitir?" numa thread (ela bloqueia) e devolve onde a resposta cai. */
    private fun perguntar(soControle: Boolean): Pair<Thread, AtomicReference<Boolean?>> {
        val app = RuntimeEnvironment.getApplication()
        val resposta = AtomicReference<Boolean?>(null)
        val t = Thread { resposta.set(ConfirmacoesTv.perguntarSempre(app, "Permitir?", "PC da visita quer os arquivos", "PC", soControle)) }
            .apply { isDaemon = true; start() }
        for (i in 0 until 150) { if (ConfirmacoesTv.atualId() != null) break; Thread.sleep(20) }
        assertNotNull("a pergunta não abriu", ConfirmacoesTv.atualId())
        return t to resposta
    }

    @Test fun perguntaSoControleNaoAceitaCliqueSemOkFisico() {
        val (th, resposta) = perguntar(soControle = true)
        val a = abrir(PerguntaTvActivity::class.java)
        val negar = a.getString(R.string.cf_negar)
        assertEquals("o foco começa no seguro", negar, (a.currentFocus as? TextView)?.text?.toString())
        // Clique de acessibilidade/performClick: sem a tecla OK de um controle de verdade, não permite.
        botao(a, a.getString(R.string.cf_permitir)).performClick()
        assertNotNull("a pergunta tem de seguir aberta", ConfirmacoesTv.atualId())
        assertNull("nada foi respondido", resposta.get())
        assertFalse(a.isFinishing)
        // VOLTAR nega e solta a thread.
        @Suppress("DEPRECATION") a.onBackPressed()
        th.join(5_000)
        assertEquals(false, resposta.get())
        assertTrue(a.isFinishing)
    }

    @Test fun perguntaComumPermiteNoClique() {
        val (th, resposta) = perguntar(soControle = false)
        val a = abrir(PerguntaTvActivity::class.java)
        assertEquals(a.getString(R.string.cf_negar), (a.currentFocus as? TextView)?.text?.toString())
        botao(a, a.getString(R.string.cf_permitir)).performClick()
        th.join(5_000)
        assertEquals(true, resposta.get())
        assertTrue(a.isFinishing)
    }

    @Test fun confirmarPedidoDaIaComecaEmNaoEVoltarNaoAceita() {
        val app = RuntimeEnvironment.getApplication()
        val antes = PedidoIa.ultimo()
        val i = Intent(app, ConfirmarIaActivity::class.java).putExtra(PedidoPendente.EXTRA_TARDIO, true)
            .putExtra(PedidoPendente.EXTRA_FRASE, "Abre o YouTube").putExtra(PedidoPendente.EXTRA_ORIGEM, "claude")
            .putExtra(PedidoPendente.EXTRA_ACOES, "{\"acoes\":[]}")
            .putExtra(PedidoPendente.EXTRA_DESCRICOES, arrayOf("Abrir o app Vídeos"))
        val a = abrir(ConfirmarIaActivity::class.java, i)
        assertEquals("o foco começa no seguro", a.getString(R.string.pp_nao), (a.currentFocus as? TextView)?.text?.toString())
        assertNotNull(botao(a, a.getString(R.string.pp_sim)))
        @Suppress("DEPRECATION") a.onBackPressed()
        assertTrue(a.isFinishing)
        ShadowLooper.idleMainLooper()
        assertSame("VOLTAR não pode criar nem aceitar pedido", antes, PedidoIa.ultimo())
    }

    @Test fun confirmarPedidoDaIaSemAcoesFechaSozinho() {
        val app = RuntimeEnvironment.getApplication()
        val i = Intent(app, ConfirmarIaActivity::class.java).putExtra(PedidoPendente.EXTRA_TARDIO, true)
        val a = abrir(ConfirmarIaActivity::class.java, i)
        assertTrue("pedido vazio não pode mostrar botão de aceitar", a.isFinishing)
    }
}
