package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.ErrosFiltrados
import br.paulo.tvlauncher.observer.ErrosTratados
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.ConscryptMode

/**
 * Exceções engolidas (caça 04/12/2026): o catch genérico do Fundo.rodar e do painel só escrevia no logcat. Agora o erro
 * fica no ErrosTratados e sai pelo erros_recentes ("tratados"), sem a mensagem (pode ter IP, nome de rede).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class ErrosTratadosTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun limpar() { AppContext.app = app; ErrosTratados.apagar(app) }

    @Test fun erroDeTarefaDeFundoFicaAnotadoSemAMensagem() = runBlocking {
        repeat(3) { Fundo.rodar("cartao-quebrado") { error("segredo 192.168.1.5 Rede da Casa") }.join() }
        val l = ErrosTratados.listar(app)
        assertEquals("um grupo só: ${l.map { it.chave }}", 1, l.size)
        assertEquals("cartao-quebrado", l[0].origem)
        assertEquals("IllegalStateException", l[0].tipo)
        assertEquals(3, l[0].vezes)
        assertTrue("o frame da tarefa: ${l[0].pilha}", l[0].pilha.any { it.contains("ErrosTratadosTest") })
        val mcp = ErrosFiltrados.json(app, 5).toString()
        assertTrue("sai no erros_recentes: $mcp", mcp.contains("\"tratados\"") && mcp.contains("cartao-quebrado"))
        assertFalse("a mensagem não sai: $mcp", mcp.contains("segredo") || mcp.contains("192.168") || mcp.contains("Rede da Casa"))
    }

    @Test fun juntosTambemAnota() {
        Fundo.juntos(2000, { throw UnsupportedOperationException("x") }, { })
        assertEquals(listOf("juntos"), ErrosTratados.listar(app).map { it.origem })
    }

    @Test fun faltaDeRedeNaoEntra() = runBlocking {
        Fundo.rodar("baixar") { throw java.net.UnknownHostException("api.sofaly.tv") }.join()
        Fundo.rodar("baixar2") { throw java.net.SocketTimeoutException() }.join()
        assertTrue(ErrosTratados.listar(app).isEmpty())
    }

    @Test fun origemSemIdETeto() {
        assertEquals("live-status-#", ErrosTratados.origem("live-status-8f3a2"))
        assertEquals("fonte-#", ErrosTratados.origem("fonte-1234"))
        assertEquals("painel GET /api/estado", ErrosTratados.origem("painel GET /api/estado"))
        var l = emptyList<ErrosTratados.Entrada>()
        for (i in 0 until 40) l = ErrosTratados.juntar(l, ErrosTratados.Entrada("o$i".replace(Regex("\\d"), "x".repeat(i % 7 + 1)), "T$i", emptyList(), 1, i.toLong(), 1))
        assertEquals(ErrosTratados.MAXIMO, l.size)
        assertEquals("mais novo primeiro", 39L, l.first().ultimo)
        assertEquals(l, ErrosTratados.deJson(ErrosTratados.paraJson(l)))
    }

    @Test fun painelAnotaOErroDaRota() {
        val f = CodeSource.file("PainelWeb.kt").readText()
        assertTrue("o 500 do painel vai para o ErrosTratados", f.contains("ErrosTratados.anotar(\"painel \${req.metodo}"))
    }
}
