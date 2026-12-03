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
        // Metadado de rádio com separador pendurado (visto na Sala): sai sem o " -" do fim, e o hífen do nome fica.
        assertEquals("\"Garden Gothique\" - Elena Kats-Chernin · Your Classical",
            SleepingIsland.tituloTocando("\"Garden Gothique\" - Elena Kats-Chernin -", " · Your Classical"))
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

    /** A chance de chuva ao lado da temperatura: a maior das próximas horas; sem chuva por vir, nada (só o tempo agora). */
    @Test fun chanceDeChuva() {
        fun e(chovendo: Boolean, vararg c: Int) = DicasClima.Entrada(chovendo,
            c.mapIndexed { i, x -> DicasClima.Hora(14 + i, 25.0, x, 3.0, true, true) }, 28, null)
        assertEquals(60, SleepingIsland.chanceDeChuva(e(false, 10, 20, 60, 40)))
        assertEquals(DicasClima.SECO, SleepingIsland.chanceDeChuva(e(false, 0, DicasClima.SECO)))
        assertNull(SleepingIsland.chanceDeChuva(e(false, 0, 10, DicasClima.SECO - 1)))
        assertEquals(5, SleepingIsland.chanceDeChuva(e(true, 5, 0)))   // chovendo agora: mostra mesmo com chance baixa
        assertNull(SleepingIsland.chanceDeChuva(e(false)))
        // Só a janela das próximas 12 horas conta: uma chuva daqui a 13 h não acende o guarda-chuva.
        assertNull(SleepingIsland.chanceDeChuva(e(false, *IntArray(12), 90)))
    }
}
