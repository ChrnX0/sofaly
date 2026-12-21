package br.paulo.tvlauncher.home

import org.junit.Assert.assertEquals
import org.junit.Test

/** Quais capas da HOME ficam com a imagem (CoverKeep, 04/12/2026). */
class CoverKeepTest {
    @Test fun recentesPrimeiroDepoisOsMaisUsadosAteOLimite() {
        val fica = CoverKeep.keep(recent = listOf("a", "b"), byUse = listOf("x", "b", "y", "z"), pinned = null, max = 4)
        assertEquals(listOf("b", "a", "x", "y"), fica.toList())
    }

    @Test fun oJogoDoCardJogosFicaAlemDoLimite() {
        val fica = CoverKeep.keep(recent = emptyList(), byUse = listOf("x", "y"), pinned = "jogo", max = 2)
        assertEquals(setOf("x", "y", "jogo"), fica)
    }

    @Test fun semUsoNemFocoFicaSoOJogo() {
        assertEquals(emptySet<String>(), CoverKeep.keep(emptyList(), emptyList(), null))
        assertEquals(setOf("j"), CoverKeep.keep(emptyList(), emptyList(), "j"))
    }

    @Test fun focoRepetidoNaoDuplicaEOMaisVelhoSai() {
        val r = mutableListOf<String>()
        for (p in listOf("a", "b", "a", "c", "d")) CoverKeep.touch(r, p, max = 3)
        assertEquals(listOf("a", "c", "d"), r)
    }
}
