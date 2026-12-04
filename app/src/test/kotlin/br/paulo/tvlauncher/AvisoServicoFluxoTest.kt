package br.paulo.tvlauncher

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import br.paulo.tvlauncher.home.HomeCards
import br.paulo.tvlauncher.home.HomeCardsTv
import br.paulo.tvlauncher.settings.Extras
import java.net.InetAddress
import java.net.ServerSocket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * Aviso de serviço fora do ar (checklist 274, 537), de ponta a ponta com dois servidores de verdade no 127.0.0.1:
 * só avisa depois de 2 testes seguidos falhando, volta ao normal quando responde, e se a TV está sem internet
 * (rede sem validar) a rodada não conta. Não verificado: o cartão desenhado na TV e um serviço da casa de verdade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class AvisoServicoFluxoTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private lateinit var firme: Servidor
    private lateinit var instavel: Servidor
    @Volatile private var statusInstavel = 200

    /** Servidor HTTP mínimo: lê o pedido e devolve só o código de status (o que o teste de serviço usa). */
    private class Servidor(private val status: () -> Int) {
        private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val porta get() = socket.localPort
        private val fio = Thread {
            while (!socket.isClosed) {
                try {
                    socket.accept().use { c ->
                        val r = c.getInputStream().bufferedReader()
                        while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break }
                        c.getOutputStream().write("HTTP/1.1 ${status()} X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    }
                } catch (_: Exception) { }
            }
        }.apply { isDaemon = true; start() }
        fun stop(@Suppress("UNUSED_PARAMETER") x: Int = 0) { socket.close() }
    }
    private fun servidor(status: () -> Int) = Servidor(status)
    private fun url(s: Servidor) = "http://127.0.0.1:${s.porta}"

    private fun redeValidada(valida: Boolean) {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (valida) shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
    }

    @Before fun prepara() {
        firme = servidor { 200 }
        instavel = servidor { statusInstavel }
        statusInstavel = 200
        Extras.definir(ctx, Extras.Chave.CARTAO_SERVICO, true)
        HomeCardsTv.editarServicos(ctx) { emptyList() }
        HomeCardsTv.editarServicos(ctx) { listOf(HomeCards.Servico("Casa", url(firme)), HomeCards.Servico("NAS", url(instavel))) }
        redeValidada(true)
    }

    @After fun limpa() { firme.stop(0); instavel.stop(0); HomeCardsTv.editarServicos(ctx) { emptyList() } }

    @Test fun soAvisaDepoisDeDoisTestesSeguidosEVoltaQuandoResponde() {
        HomeCardsTv.testarServicos(ctx, forcar = true)
        assertNull("tudo respondendo", HomeCardsTv.textoServicoFora(ctx))

        statusInstavel = 500
        HomeCardsTv.testarServicos(ctx, forcar = true)
        assertNull("1 falha só pode ser Wi-Fi piscando", HomeCardsTv.textoServicoFora(ctx))
        val mudou = HomeCardsTv.testarServicos(ctx, forcar = true)
        assertTrue("2 falhas seguidas: o fora do ar mudou", mudou)
        assertEquals(listOf("NAS"), HomeCardsTv.foraDoArTodos(ctx))
        assertTrue(HomeCardsTv.textoServicoFora(ctx)!!.contains("NAS"))

        statusInstavel = 200
        assertTrue("voltou: o fora do ar mudou de novo", HomeCardsTv.testarServicos(ctx, forcar = true))
        assertNull(HomeCardsTv.textoServicoFora(ctx))
    }

    @Test fun codigo4xxContaComoRespondendoEChaveDesligadaNaoTesta() {
        statusInstavel = 404
        repeat(3) { HomeCardsTv.testarServicos(ctx, forcar = true) }
        assertTrue("404 é o servidor respondendo", HomeCardsTv.foraDoArTodos(ctx).isEmpty())
        statusInstavel = 500
        Extras.definir(ctx, Extras.Chave.CARTAO_SERVICO, false)
        assertFalse(HomeCardsTv.testarServicos(ctx, forcar = true))
        assertNull(HomeCardsTv.textoServicoFora(ctx))
    }

    @Test fun tvSemInternetNaoViraTudoForaDoAr() {
        redeValidada(false)
        statusInstavel = 500
        repeat(3) { HomeCardsTv.testarServicos(ctx, forcar = true) }
        redeValidada(true)
        assertTrue("rodadas sem rede validada não contam", HomeCardsTv.foraDoArTodos(ctx).isEmpty())
        assertNotNull(HomeCardsTv.servicos(ctx).firstOrNull())
    }
}
