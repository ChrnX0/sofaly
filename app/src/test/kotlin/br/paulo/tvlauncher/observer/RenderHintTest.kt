package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.home.HomeDrawDebug
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A parte pura da dica de CPU da HOME (RenderHint): achar a RenderThread e somar o trabalho do quadro. */
class RenderHintTest {
    @get:Rule val pasta = TemporaryFolder()

    private fun tarefa(tid: String, nome: String?) {
        val d = File(pasta.root, tid).apply { mkdirs() }
        if (nome != null) File(d, "comm").writeText("$nome\n")   // o kernel termina o comm com \n
    }

    @Test fun achaAsThreadsPeloNome() {
        tarefa("812", "RenderThread"); tarefa("90", "RenderThread"); tarefa("77", "main")
        tarefa("abc", "RenderThread")   // pasta que não é tid
        tarefa("95", null)              // thread que morreu no meio da leitura
        assertEquals(listOf(90, 812), RenderHint.tidsPorNome(pasta.root, "RenderThread"))
        assertEquals(emptyList<Int>(), RenderHint.tidsPorNome(File(pasta.root, "nao-existe"), "RenderThread"))
    }

    @Test fun trabalhoIgnoraEtapasSemMedida() {
        // FrameMetrics devolve -1 para etapa que não houve; não pode descontar do total.
        assertEquals(9_000_000L, RenderHint.trabalhoNs(1_000_000, -1, 3_000_000, 0, 5_000_000))
        assertEquals(0L, RenderHint.trabalhoNs(-1, -1))
    }

    @Test fun pecaDeAbParaOAdb() {
        assertTrue(RenderHint.PECA in HomeDrawDebug.PECAS)
        assertTrue("o alvo cabe numa batida de 60 Hz", RenderHint.ALVO_NS < 16_666_667L)
    }
}
