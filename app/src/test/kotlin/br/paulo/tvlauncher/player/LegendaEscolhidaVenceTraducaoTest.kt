package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 29/11/2026 (Revisão, v478814): legenda baixada por "Buscar legenda na internet" com "Traduzir na TV" ligado sumia na
 * volta ao filme. A tradução gravava a parte dela por cima da escolhida e marcava "pela metade"; ao reabrir, o player
 * apagava a "tradução pela metade", isto é, a legenda da pessoa.
 */
class LegendaEscolhidaVenceTraducaoTest {
    @Test fun traducaoNaoGravaDepoisDeParar() {
        val parar = AtomicBoolean(false)
        var gravou = 0
        assertTrue(LegendaTraduzida.gravarSeSegue(parar) { gravou++ })
        parar.set(true)
        assertFalse("parou: não grava", LegendaTraduzida.gravarSeSegue(parar) { gravou++ })
        assertEquals(1, gravou)
    }

    /** A escolhida segura a trava e manda parar; a tradução, que esperava a trava, não grava mais. */
    @Test fun escolhidaNaTravaGanhaDaTraducaoQueEspera() {
        val parar = AtomicBoolean(false)
        val ordem = java.util.Collections.synchronizedList(ArrayList<String>())
        val segurando = CountDownLatch(1)
        val escolhida = Thread {
            synchronized(LegendaBaixar.TRAVA) { segurando.countDown(); Thread.sleep(200); parar.set(true); ordem += "escolhida" }
        }
        escolhida.start()
        assertTrue(segurando.await(2, TimeUnit.SECONDS))
        val gravou = LegendaTraduzida.gravarSeSegue(parar) { ordem += "traducao" }
        escolhida.join()
        assertFalse(gravou)
        assertEquals(listOf("escolhida"), ordem)
    }

    @Test fun oPlayerParaATraducaoAntesDeGravarAEscolhida() {
        val vod = CodeSource.file("VodSkipAndSync.kt").readText()
        assertTrue("baixarLegenda para a tradução dentro do baixar (sob a trava)",
            "LegendaBaixar.baixar(this, k, c) { pararTraducao.set(true); LegendaTraduzida.esquecer(this, k) }" in vod)
        val trad = CodeSource.file("LegendaTraduzida.kt").readText()
        assertEquals("os dois pedaços da tradução gravam por gravarSeSegue", 2, Regex("""gravarSeSegue\(parar\)""").findAll(trad).count())
    }
}
