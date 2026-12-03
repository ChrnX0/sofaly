package br.paulo.tvlauncher

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [Fundo.Fila] (caça 03/12/2026): roda fora de quem chama, uma tarefa por vez, na ordem em que chegaram. */
class FundoFilaTest {
    @Test fun emOrdemUmaDeCadaVezForaDeQuemChama() {
        val fila = Fundo.Fila("teste-fila")
        val ordem = Collections.synchronizedList(ArrayList<Int>())
        val threads = Collections.synchronizedSet(HashSet<Thread>())
        val acabou = CountDownLatch(200)
        var dentro = 0
        var sobrepos = false
        val trava = Any()
        repeat(200) { i ->
            fila.rodar {
                synchronized(trava) { dentro++; if (dentro > 1) sobrepos = true }
                threads += Thread.currentThread()
                if (i % 50 == 0) Thread.sleep(5)
                ordem += i
                synchronized(trava) { dentro-- }
                acabou.countDown()
            }
        }
        assertTrue("a fila andou", acabou.await(10, TimeUnit.SECONDS))
        assertEquals("na ordem de chegada", (0 until 200).toList(), ordem.toList())
        assertTrue("nunca duas ao mesmo tempo", !sobrepos)
        assertTrue("nunca na thread de quem chamou", Thread.currentThread() !in threads)
    }
}
