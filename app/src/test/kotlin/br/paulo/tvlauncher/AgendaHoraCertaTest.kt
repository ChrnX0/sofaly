package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.GravacaoRegras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** Caça 02/12/2026: gravação semanal no horário de verão e rotina "uma vez" que perdeu a hora. */
class AgendaHoraCertaTest {
    private val ny = TimeZone.getTimeZone("America/New_York")

    private fun hora(ms: Long): Int = Calendar.getInstance(ny).apply { timeInMillis = ms }.get(Calendar.HOUR_OF_DAY)

    @Test fun semanalFicaNaMesmaHoraDepoisDoHorarioDeVerao() {
        // Domingo 2/3/2025 21:00 em Nova York; o horário de verão começa 9/3.
        val inicio = Calendar.getInstance(ny).apply { clear(); set(2025, Calendar.MARCH, 2, 21, 0) }.timeInMillis
        val depois = GravacaoRegras.maisSemanas(inicio, 1, ny)
        assertEquals(21, hora(depois))
        assertEquals(21, hora(GravacaoRegras.maisSemanas(inicio, 40, ny)))   // e volta do horário de verão em novembro
    }

    private fun rotina(id: Int, dias: Int, ativa: Boolean = true) =
        Rotinas.Rotina(id = id, hora = 7, minuto = 0, dias = dias, acao = Rotinas.Acao.values().first(), ativa = ativa)

    @Test fun umaVezQuePerdeuAHoraDesliga() {
        val em = 1_000_000_000L
        assertEquals(3, Rotinas.perdida(3, em, em + 16 * 60_000L, listOf(rotina(3, 0))))
    }

    @Test fun naoMexeNaRepetidaNemNaQueAindaVem() {
        val em = 1_000_000_000L
        assertNull(Rotinas.perdida(3, em, em + 16 * 60_000L, listOf(rotina(3, 0b1111111))))   // toda semana
        assertNull(Rotinas.perdida(3, em, em + 5 * 60_000L, listOf(rotina(3, 0))))            // ainda na folga
        assertNull(Rotinas.perdida(3, em, em + 16 * 60_000L, listOf(rotina(3, 0, ativa = false))))
        assertNull(Rotinas.perdida(0, 0, em, listOf(rotina(3, 0))))
    }
}
