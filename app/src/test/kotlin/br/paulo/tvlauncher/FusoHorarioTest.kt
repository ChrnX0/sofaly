package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.AgendaPerfis
import br.paulo.tvlauncher.alarm.ProximoAlarme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Caça de 04/12/2026: fuso e horário de verão. As contas que marcam "hora de parede" (07:00, domingo 20h, 14:00 ->
 * perfil do Pedro) têm que cair na mesma hora do relógio no dia em que o relógio adianta ou atrasa, e o que fica
 * agendado num instante fixo tem que ser refeito quando o fuso muda (HoraMudouReceiver).
 */
class FusoHorarioTest {
    private val berlim = TimeZone.getTimeZone("Europe/Berlin")      // 29/03/2026 02:00 -> 03:00; 25/10/2026 03:00 -> 02:00
    private val sp2018 = TimeZone.getTimeZone("America/Sao_Paulo")  // 04/11/2018 00:00 -> 01:00 (a meia-noite não existe)

    private fun em(z: TimeZone, ano: Int, mes: Int, dia: Int, h: Int, m: Int = 0) =
        Calendar.getInstance(z).apply { clear(); set(ano, mes, dia, h, m) }.timeInMillis

    private fun horaDe(z: TimeZone, ms: Long) = Calendar.getInstance(z).apply { timeInMillis = ms }.let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
    private fun diaDe(z: TimeZone, ms: Long) = Calendar.getInstance(z).apply { timeInMillis = ms }.get(Calendar.DAY_OF_MONTH)

    @Test fun agendaDaFamiliaNaMesmaHoraDeParedeNaTrocaDeHorario() {
        val pedro = AgendaPerfis.Entrada("pedro", AgendaPerfis.TODOS, 14 * 60)
        // Sábado 28/03 às 15h: a próxima é domingo 29/03 às 14:00 de Berlim, já no horário de verão.
        val (_, prox) = AgendaPerfis.proxima(listOf(pedro), em(berlim, 2026, Calendar.MARCH, 28, 15), berlim)!!
        assertEquals(29, diaDe(berlim, prox)); assertEquals(14 * 60, horaDe(berlim, prox))
        // E no fim do horário de verão (25/10): também 14:00.
        val (_, volta) = AgendaPerfis.proxima(listOf(pedro), em(berlim, 2026, Calendar.OCTOBER, 24, 15), berlim)!!
        assertEquals(25, diaDe(berlim, volta)); assertEquals(14 * 60, horaDe(berlim, volta))
        // Perguntada logo depois da meia-noite que não existiu (São Paulo, 04/11/2018 01:10): ainda hoje às 14:00.
        val (_, sp) = AgendaPerfis.proxima(listOf(pedro), em(sp2018, 2018, Calendar.NOVEMBER, 4, 1, 10), sp2018)!!
        assertEquals(4, diaDe(sp2018, sp)); assertEquals(14 * 60, horaDe(sp2018, sp))
    }

    @Test fun trocaDaMadrugadaNoDiaQueAHoraNaoExiste() {
        // 02:30 de 29/03 não existe em Berlim: a troca acontece (03:30, a hora "empurrada"), não some nem vai para o dia seguinte.
        val madrugada = AgendaPerfis.Entrada("pais", AgendaPerfis.TODOS, 2 * 60 + 30)
        val (_, prox) = AgendaPerfis.proxima(listOf(madrugada), em(berlim, 2026, Calendar.MARCH, 29, 0, 30), berlim)!!
        assertEquals(29, diaDe(berlim, prox))
        assertTrue("no dia, depois da meia-noite", prox > em(berlim, 2026, Calendar.MARCH, 29, 0, 30))
        // E no dia seguinte volta às 02:30 certinho (não herda o empurrão).
        val (_, depois) = AgendaPerfis.proxima(listOf(madrugada), prox, berlim)!!
        assertEquals(30, diaDe(berlim, depois)); assertEquals(2 * 60 + 30, horaDe(berlim, depois))
    }

    @Test fun retrospectivaDomingoAsVinteNoDomingoDaTroca() {
        // 29/03/2026 é domingo e o dia da troca: a retrospectiva sai às 20:00 de parede, não 19:00 nem 21:00.
        val sab = em(berlim, 2026, Calendar.MARCH, 28, 12)
        val dom = Retrospectiva.proximoDomingo(sab, Calendar.getInstance(berlim))
        assertEquals(29, diaDe(berlim, dom)); assertEquals(Retrospectiva.HORA * 60, horaDe(berlim, dom))
        val domOut = Retrospectiva.proximoDomingo(em(berlim, 2026, Calendar.OCTOBER, 24, 12), Calendar.getInstance(berlim))
        assertEquals(25, diaDe(berlim, domOut)); assertEquals(Retrospectiva.HORA * 60, horaDe(berlim, domOut))
    }

    @Test fun despertadorDasSeteDepoisDaTroca() {
        // Seg a sex 07:00, perguntado na sexta 27/03 às 8h: segunda 30/03 às 07:00 (horário de verão), não 06:00/08:00.
        val prox = ProximoAlarme.calcular(7, 0, 0b0111110, em(berlim, 2026, Calendar.MARCH, 27, 8), berlim)!!
        assertEquals(30, diaDe(berlim, prox)); assertEquals(7 * 60, horaDe(berlim, prox))
    }

    /**
     * Quem arma um alarme do sistema (RTC) numa hora de parede tem que ser refeito pelo HoraMudouReceiver quando o fuso
     * muda: o instante foi calculado com o fuso de antes. Faltavam a agenda da família e a retrospectiva (04/12/2026).
     * Ficam de fora só os que guardam um INSTANTE (não mudam com o fuso), cada um com o porquê.
     */
    @Test fun todoAlarmeDeHoraDeParedeEReagendadoQuandoOFusoMuda() {
        val instanteFixo = mapOf(
            "Gravacoes" to "começo do programa no guia (instante do guia, em UTC)",
            "Desligamento" to "daqui a N minutos",
            "ModoHospede" to "a saída é um instante guardado",
        )
        val receiver = CodeSource.file("HoraMudouReceiver.kt").readText()
        val faltam = CodeSource.all().filter { f ->
            val t = f.readText()
            f.name != "HoraMudouReceiver.kt" && Regex("""AlarmManager\.RTC""").containsMatchIn(t)
        }.map { it.name.removeSuffix(".kt") }.filter { nome ->
            nome !in instanteFixo && !Regex("""\b$nome\.(re)?agendar\(""").containsMatchIn(receiver)
        }.toList()
        assertTrue("arma alarme RTC e não é refeito no HoraMudouReceiver (ou entre em instanteFixo com o motivo): $faltam", faltam.isEmpty())
    }
}
