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

    // ---- a ilha do descanso mais útil (03/12/2026)

    @Test fun emQuanto_soNaUltimaHora() {
        assertNull(SleepingIsland.emQuanto(0))                      // já começou: volta a hora
        assertEquals(1, SleepingIsland.emQuanto(20_000))            // segundos viram 1 min (para cima)
        assertEquals(25, SleepingIsland.emQuanto(24 * 60_000L + 1))
        assertEquals(60, SleepingIsland.emQuanto(60 * 60_000L))
        assertNull(SleepingIsland.emQuanto(60 * 60_000L + 1))       // mais de 1 h: só a hora
    }

    private fun horas(chance: (Int) -> Int) = (0 until 24).map { i ->
        DicasClima.Hora((14 + i) % 24, 25.0, chance(i), 2.0, true, 14 + i < 24) }

    @Test fun climaMudando_chuvaChegando() {
        val f = SleepingIsland.climaMudando(DicasClima.Entrada(false, horas { if (it >= 2) 70 else 10 }, 28, 10))
        assertEquals(DicasClima.TipoFrase.CHUVA_AS, f?.tipo); assertEquals(16, f?.a); assertEquals(70, f?.b)
        // Longe demais (5 h) ou já chovendo na hora de agora: a ilha não fala
        assertNull(SleepingIsland.climaMudando(DicasClima.Entrada(false, horas { if (it >= 5) 70 else 10 }, 28, 10)))
        assertNull(SleepingIsland.climaMudando(DicasClima.Entrada(false, horas { 80 }, 28, 10)))
        assertNull(SleepingIsland.climaMudando(DicasClima.Entrada(false, horas { 10 }, 28, 10)))
    }

    @Test fun climaMudando_chuvaParando() {
        val f = SleepingIsland.climaMudando(DicasClima.Entrada(true, horas { if (it < 3) 80 else 10 }, 28, 10))
        assertEquals(DicasClima.TipoFrase.PARA_AS, f?.tipo); assertEquals(17, f?.a)
        assertNull(SleepingIsland.climaMudando(DicasClima.Entrada(true, horas { 80 }, 28, 10)))
    }

    @Test fun amanha_soDeNoite() {
        val z = java.time.ZoneId.of("America/Sao_Paulo")
        fun ms(h: Int) = java.time.ZonedDateTime.of(2026, 12, 3, h, 0, 0, 0, z).toInstant().toEpochMilli()
        assertNull(SleepingIsland.amanha(ms(17), z))
        val (de, ate) = SleepingIsland.amanha(ms(22), z)!!
        assertEquals(java.time.ZonedDateTime.of(2026, 12, 4, 0, 0, 0, 0, z).toInstant().toEpochMilli(), de)
        assertEquals(24 * 3_600_000L, ate - de)
    }

    @Test fun climaEAmanhaNaFila() {
        val f = BarraIlha.fila(BarraIlha.Estado(clima = "Chuva por volta das 17h · 70%", amanhaAgenda = "Amanhã · Reunião · 8:30",
            amanha = "Amanhã · Sol, 30° / 19°"))
        assertEquals(listOf(BarraIlha.Tipo.CLIMA, BarraIlha.Tipo.AGENDA, BarraIlha.Tipo.AMANHA), f.map { it.tipo })
    }
}
