package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.ConviteSimklRegras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** O convite do Simkl na ficha: 5 títulos por dia, e redesenhar a mesma ficha não gasta vaga. */
class ConviteSimklRegrasTest {
    private val hoje = "2026-12-15"

    @Test fun redesenharAMesmaFichaNaoGastaVaga() {
        var fichas: Set<String> = emptySet()
        repeat(12) { fichas = ConviteSimklRegras.decidir(hoje, hoje, fichas, "s|serie1") ?: error("convite sumiu no redesenho $it") }
        assertEquals(setOf("s|serie1"), fichas)
    }

    @Test fun sextoTituloDoDiaNaoMostra() {
        var fichas: Set<String> = emptySet()
        for (i in 1..ConviteSimklRegras.POR_DIA) fichas = ConviteSimklRegras.decidir(hoje, hoje, fichas, "f|$i") ?: error("título $i deveria mostrar")
        assertNull(ConviteSimklRegras.decidir(hoje, hoje, fichas, "f|6"))
    }

    @Test fun tituloJaContadoContinuaMostrandoComAsVagasCheias() {
        val cheias = (1..ConviteSimklRegras.POR_DIA).map { "f|$it" }.toSet()
        assertEquals(cheias, ConviteSimklRegras.decidir(hoje, hoje, cheias, "f|3"))
    }

    @Test fun diaNovoZeraAsVagas() {
        val ontem = (1..ConviteSimklRegras.POR_DIA).map { "f|$it" }.toSet()
        assertEquals(setOf("f|9"), ConviteSimklRegras.decidir("2026-12-14", hoje, ontem, "f|9"))
        assertNotNull(ConviteSimklRegras.decidir("", hoje, emptySet(), "s|x"))
    }
}
