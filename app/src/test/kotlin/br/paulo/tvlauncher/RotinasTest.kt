package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RotinasTest {
    @Test fun idaEVoltaPeloJson() {
        val l = listOf(
            Rotinas.Rotina(2, 23, 0, 0b1111111, Rotinas.Acao.DESLIGAR, ocioso = 60),
            Rotinas.Rotina(1, 7, 30, 0b0111110, Rotinas.Acao.ABRIR, pacote = "com.exemplo.jornal"),
        )
        assertEquals(l.sortedBy { it.hora }, Rotinas.deJson(Rotinas.paraJson(l)))
    }

    @Test fun itemEstragadoSaiSozinho() {
        val l = Rotinas.deJson("""[{"id":1,"hora":7,"minuto":0,"dias":62,"acao":"LIGAR"},{"id":2,"hora":8,"acao":"VOAR"},"lixo"]""")
        assertEquals(1, l.size)
        assertEquals(Rotinas.Acao.LIGAR, l[0].acao)
    }

    @Test fun naoQuebraComTextoInvalido() = assertEquals(emptyList<Rotinas.Rotina>(), Rotinas.deJson("{nada"))

    @Test fun desligarComOcio() {
        assertTrue(Rotinas.podeDesligar(0, 0, false))          // sem condição: sempre
        assertFalse(Rotinas.podeDesligar(60, 120, false))      // sem ver as teclas não arrisca
        assertFalse(Rotinas.podeDesligar(60, 10, true))        // alguém mexeu há 10 min
        assertTrue(Rotinas.podeDesligar(60, 61, true))
    }

    @Test fun desligarComOcioNaoCortaOFilme() {   // caça 03/12/2026: filme sem tecla há 60 min era cortado às 23h
        assertFalse(Rotinas.podeDesligar(60, 61, true, midiaTocando = true))
        assertTrue(Rotinas.podeDesligar(60, 180, true, midiaTocando = true))     // o teto do "Desligar sem uso": TV esquecida
        assertFalse(Rotinas.podeDesligar(240, 200, true, midiaTocando = true))   // tempo escolhido maior que o teto vale
        assertTrue(Rotinas.podeDesligar(0, 0, false, midiaTocando = true))       // "desligar sempre" continua sempre
    }

    @Test fun rotinaQueNaoChegouNaHoraRodaAte15Min() {   // caça 03/12/2026: reinício às 07:00 empurrava para amanhã
        val em = 1_000_000_000L
        assertTrue(Rotinas.recuperavel(3, em, em + 3 * 60_000L))
        assertTrue(Rotinas.recuperavel(3, em, em))
        assertFalse(Rotinas.recuperavel(3, em, em + 16 * 60_000L))   // passou da folga: o [perdida] cuida
        assertFalse(Rotinas.recuperavel(3, em, em - 1))              // ainda vem
        assertFalse(Rotinas.recuperavel(0, em, em + 1))
        assertFalse(Rotinas.recuperavel(3, 0L, em))
        // o alarme que chega logo depois da recuperação não roda de novo; o teste pelo adb sempre roda
        assertTrue(Rotinas.repetida(true, em, em))
        assertFalse(Rotinas.repetida(true, em, em - 86_400_000L))
        assertFalse(Rotinas.repetida(false, em, em))
    }

    /** 15/11/2026: duas rotinas no mesmo minuto rodam juntas (antes a segunda pulava para o dia seguinte, todo dia). */
    @Test fun rotinasNoMesmoMinutoRodamJuntas() {
        val fuso = java.util.TimeZone.getDefault()
        val c = java.util.Calendar.getInstance(fuso).apply { set(2026, 10, 16, 22, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }
        val previsto = c.timeInMillis
        val todos = 0b1111111
        val a = Rotinas.Rotina(1, 22, 0, todos, Rotinas.Acao.CENA, cena = "Noite")
        val b = Rotinas.Rotina(2, 22, 0, todos, Rotinas.Acao.DESLIGAR)
        val outra = Rotinas.Rotina(3, 22, 1, todos, Rotinas.Acao.DESLIGAR)
        val desligada = Rotinas.Rotina(4, 22, 0, todos, Rotinas.Acao.LIGAR, ativa = false)
        assertEquals(previsto, Rotinas.horaPrevista(a, previsto + 40_000))   // alarme chegou 40 s atrasado
        assertEquals(listOf(b), Rotinas.mesmoHorario(listOf(a, b, outra, desligada), a, previsto))
    }

    @Test fun alarmeForaDaHoraNaoRoda() {
        val r = Rotinas.Rotina(9, 23, 0, 0b1111111, Rotinas.Acao.DESLIGAR)
        val c = java.util.Calendar.getInstance().apply { set(2026, 10, 18, 23, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }
        val hora = c.timeInMillis
        assertEquals(false, Rotinas.atrasada(r, hora + 30_000))          // na hora (alarme atrasou 30 s)
        assertEquals(false, Rotinas.atrasada(r, hora + 10 * 60_000))     // 10 min: ainda vale
        assertEquals(true, Rotinas.atrasada(r, hora + 40 * 60_000))      // 40 min: fora
        assertEquals(true, Rotinas.atrasada(r, hora - 8 * 3600_000L))    // relógio velho: disparou às 15h
    }
}
