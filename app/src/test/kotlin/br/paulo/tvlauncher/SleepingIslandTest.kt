package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.screensaver.SleepingIsland
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A fila da Ilha no descanso (02/12/2026): os textos montados e a mesma ordem da [BarraIlha]. */
class SleepingIslandTest {
    @Test fun tituloTocando() {
        assertEquals("Hey Jude · The Beatles", SleepingIsland.tituloTocando("Hey Jude", "The Beatles"))
        assertEquals("Rádio X", SleepingIsland.tituloTocando("Rádio X", "rádio x"))   // rádio sem música: não repete
        assertEquals("Rádio X", SleepingIsland.tituloTocando(" Rádio X ", ""))
        assertNull(SleepingIsland.tituloTocando("  ", "Beatles"))
    }

    @Test fun aniversario() {
        assertNull(SleepingIsland.aniversario("Aniversário", emptyList()))
        assertEquals("Aniversário · Ana faz anos hoje", SleepingIsland.aniversario("Aniversário", listOf("Ana faz anos hoje")))
        assertEquals("Aniversário · Ana faz anos hoje  +1",
            SleepingIsland.aniversario("Aniversário", listOf("Ana faz anos hoje", "Bia faz anos amanhã")))
    }

    /** O que o descanso monta passa pela mesma fila da HOME: campainha primeiro, música antes do aniversário. */
    @Test fun mesmaOrdemDaHome() {
        val f = BarraIlha.fila(BarraIlha.Estado(
            campainha = "Campainha · 22:38", campainhaHaMs = 30_000L,
            tocandoTitulo = SleepingIsland.tituloTocando("Hey Jude", "The Beatles"), tocando = true,
            aniversario = SleepingIsland.aniversario("Aniversário", listOf("Ana faz anos hoje"))))
        assertEquals(listOf(BarraIlha.Tipo.CAMPAINHA, BarraIlha.Tipo.TOCANDO, BarraIlha.Tipo.ANIVERSARIO), f.map { it.tipo })
        assertEquals("Hey Jude" to "The Beatles", BarraIlha.tituloEDetalhe(f[1].texto))
    }
}
