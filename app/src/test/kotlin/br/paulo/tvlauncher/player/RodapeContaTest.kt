package br.paulo.tvlauncher.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** O pé da ficha do canal (24/11/2026): nada cortado, rótulo sozinho some. */
class RodapeContaTest {
    private val topo = listOf(70, 100, 100, 100)        // "DEPOIS" + 3 programas

    @Test fun sobraEspacoMostraTudo() = assertEquals(4, RodapeConta.escolher(topo, 1000))
    @Test fun soOQueCabeInteiro() = assertEquals(3, RodapeConta.escolher(topo, 290))
    @Test fun rotuloSozinhoSome() = assertEquals(0, RodapeConta.escolher(topo, 150))
    @Test fun semProgramas() = assertEquals(0, RodapeConta.escolher(emptyList(), 250))
    @Test fun nadaCabe() = assertEquals(0, RodapeConta.escolher(topo, 30))
}
