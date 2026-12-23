package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A fila de gravação do cache: não cresce sem limite, não para numa falha e dá a vez a quem lê para a tela. */
class DiskWriteQueueTest {
    private val gravados = java.util.Collections.synchronizedList(ArrayList<String>())
    private val gravar = { f: File, _: ByteArray -> gravados += f.name; Unit }

    @Test fun passouDoTetoSaiOMaisAntigo() {
        val tarefas = ArrayList<() -> Unit>()
        val fila = DiskWriteQueue(100, quietMs = 0) { tarefas += it }
        for (n in 1..50) { fila.put(File("f$n"), ByteArray(40), gravar); assertTrue(fila.pendingBytes() <= 100) }
        assertNull(fila.pending(File("f48")))
        assertNotNull(fila.pending(File("f49")))
        assertEquals("uma tarefa só", 1, tarefas.size)
        tarefas.single()()
        assertEquals(listOf("f49", "f50"), gravados)
        assertEquals(0, fila.pendingBytes())
        fila.put(File("depois"), ByteArray(1), gravar)   // esvaziou: a próxima gravação começa outra tarefa
        assertEquals(2, tarefas.size)
    }

    @Test fun maiorQueOTetoAindaEGravado() {
        val fila = DiskWriteQueue(10, quietMs = 0) { it() }
        fila.put(File("grande"), ByteArray(500), gravar)
        assertEquals(listOf("grande"), gravados)
        assertEquals(0, fila.pendingBytes())
    }

    @Test fun mesmoArquivoFicaSoONovo() {
        var tarefa: (() -> Unit)? = null
        val fila = DiskWriteQueue(100, quietMs = 0) { tarefa = it }
        fila.put(File("a"), ByteArray(30), gravar)
        fila.put(File("a"), ByteArray(20), gravar)
        assertEquals(20, fila.pendingBytes())
        tarefa!!()
        assertEquals(listOf("a"), gravados)
    }

    @Test fun umaFalhaNaoParaAsOutras() {
        var tarefa: (() -> Unit)? = null
        val fila = DiskWriteQueue(100, quietMs = 0) { tarefa = it }
        fila.put(File("ruim"), ByteArray(1)) { _, _ -> throw java.io.IOException("disco cheio") }
        fila.put(File("boa"), ByteArray(1), gravar)
        tarefa!!()
        assertEquals(listOf("boa"), gravados)
        assertNull(fila.pending(File("ruim")))
    }

    @Test fun esperaATelaPararDeLer() {
        val fila = DiskWriteQueue(100, quietMs = 200) { t -> Thread(t).apply { isDaemon = true }.start() }
        val gravou = CountDownLatch(1)
        DiskWriteQueue.reading {
            fila.put(File("a"), ByteArray(1)) { _, _ -> gravou.countDown() }
            assertFalse("gravou no meio da leitura", gravou.await(500, TimeUnit.MILLISECONDS))
            assertNotNull(fila.pending(File("a")))
        }
        assertTrue(gravou.await(5, TimeUnit.SECONDS))
    }
}
