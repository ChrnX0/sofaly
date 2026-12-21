package br.paulo.tvlauncher.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Dois celulares mandando arquivo ao mesmo tempo (04/12/2026): cada pedido do painel chega numa thread; o Chromecast ainda
 * busca (GET/Range) em outras. Prova que o cadastro de fichas não se corrompe nem lança sob essa carga.
 */
class CastShareConcorrenciaTest {
    private fun get(path: String) = "GET $path HTTP/1.1\r\nHost: x\r\nRange: bytes=0-9\r\n\r\n"

    @Test(timeout = 30_000) fun cadastrarEServirDeVariasThreadsNaoQuebra() {
        val s = CastShare(maxEntries = 8)
        val erros = ConcurrentLinkedQueue<Throwable>()
        val caminhos = ConcurrentLinkedQueue<String>()
        val pool = Executors.newFixedThreadPool(8)
        val largada = CountDownLatch(1)
        repeat(8) { t ->
            pool.execute {
                try {
                    largada.await()
                    repeat(300) { i ->
                        val p = s.add("/f$t-$i", 1000, "video/mp4", "v$t-$i.mp4")
                        caminhos += p
                        val r = s.answer(get(p))
                        // Com a ficha viva é 206; se outra thread já a empurrou para fora do teto (8) é 404. Nunca erro de servidor.
                        assertTrue("status ${r.status}", r.status == 206 || r.status == 404)
                        s.count()
                    }
                } catch (e: Throwable) { erros += e }
            }
        }
        largada.countDown(); pool.shutdown()
        assertTrue(pool.awaitTermination(25, TimeUnit.SECONDS))
        assertTrue(erros.joinToString { it.toString() }, erros.isEmpty())
        assertTrue("teto de fichas respeitado: ${s.count()}", s.count() <= 8)
        assertEquals("toda ficha é única", caminhos.size, caminhos.map { it.split('/')[2] }.toSet().size)
    }

    @Test fun dezFichasSeguidasMantemSoAsOitoUltimas() {
        val s = CastShare(maxEntries = 8)
        val p = (0 until 10).map { s.add("/f$it", 10, "video/mp4", "v$it.mp4") }
        assertEquals(8, s.count())
        assertEquals(404, s.answer(get(p[0])).status); assertEquals(404, s.answer(get(p[1])).status)
        for (i in 2 until 10) assertEquals(206, s.answer(get(p[i])).status)
    }
}
