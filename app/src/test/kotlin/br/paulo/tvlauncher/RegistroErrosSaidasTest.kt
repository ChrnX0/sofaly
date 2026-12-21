package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.PlayerExitRules
import br.paulo.tvlauncher.observer.RegistroErros
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * As saídas do :player gravadas no registro de erros (PlayerExits, caça 02/12/2026): a data da entrada é a da saída, e
 * só queda e travada contam como queda da versão (o "estável" do relatório de compatibilidade e o Relatar).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class RegistroErrosSaidasTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @After fun limpar() = RegistroErros.apagarTodos(ctx)

    private fun gravar(quando: Long, motivo: Int) = RegistroErros.gravarTexto(ctx, quando, PlayerExitRules.texto(
        PlayerExitRules.Saida(quando, "tv.sofaly.launcher:player", motivo, 100, 0, "desc", 300_000L, 410_000L),
        "1.0 (483661)", "Android 14 · TV"))

    @Test fun aDataDaEntradaEADaSaida() {
        // Primeira leitura (3 dias para trás): uma saída de anteontem não pode cair nas 24 h de agora.
        val anteontem = System.currentTimeMillis() - 2L * 24 * 3_600_000L
        gravar(anteontem, PlayerExitRules.CRASH_NATIVE)
        val e = RegistroErros.listar(ctx).single()
        assertEquals(anteontem / 1000, e.quando / 1000)   // alguns sistemas de arquivo guardam só segundos
    }

    @Test fun memoriaESinalNaoContamComoQueda() {
        val agora = System.currentTimeMillis()
        gravar(agora - 3_000, PlayerExitRules.LOW_MEMORY)
        gravar(agora - 2_000, PlayerExitRules.SIGNALED)
        gravar(agora - 1_000, PlayerExitRules.CRASH_NATIVE)
        val l = RegistroErros.listar(ctx)
        assertEquals(3, l.size)   // todas ficam no registro (Diagnóstico, ERROS, MCP)
        val quedas = l.filter { it.queda && it.daVersao(483661L) }
        assertEquals(listOf("ProcessExit_CRASH_NATIVE"), quedas.map { it.resumo.substringBefore(':') })
        assertFalse(l.first { it.resumo.startsWith("ProcessExit_LOW_MEMORY") }.queda)
        assertTrue(l.first { it.resumo.startsWith("ProcessExit_CRASH_NATIVE") }.queda)
    }

    @Test fun erroDeTesteDoAdbNaoContaComoQueda() {
        // #2249: o TESTE_ERRO do adb aparecia no erros_recentes como queda do launcher.
        RegistroErros.gravar(ctx, "adb", IllegalStateException(RegistroErros.MENSAGEM_TESTE))
        val e = RegistroErros.listar(ctx).single()
        assertTrue(e.teste)
        assertFalse(e.queda)
        val mcp = br.paulo.tvlauncher.observer.ErrosFiltrados.json(ctx, 5)
        assertEquals(0, mcp.getJSONArray("erros").length())
        assertEquals(1, mcp.getInt("testes"))
    }
}
