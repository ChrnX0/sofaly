package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.HoraDormir
import br.paulo.tvlauncher.family.TempoTela
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hora de dormir e Tempo de tela na virada da meia-noite e no fuso (checklist 248, 547, 264, 548), andando o relógio minuto
 * a minuto. Só a regra: quem fecha o app (acessibilidade) e a TV real não foram verificados aqui.
 */
class FamiliaViradaDoDiaTest {
    private val padrao = HoraDormir.Janela(21 * 60, 6 * 60 + 30)

    private fun min(h: Int, m: Int) = h * 60 + m

    @Test fun horaDeDormirViraAMeiaNoiteSemFalhaNemSobra() {
        // 21:00 até 06:30, todo dia: os dois lados da meia-noite estão dentro; 06:30 e 20:59 estão fora.
        for ((hora, esperado) in listOf(
            min(20, 59) to false, min(21, 0) to true, min(23, 59) to true, min(0, 0) to true, min(0, 1) to true,
            min(6, 29) to true, min(6, 30) to false, min(12, 0) to false)) {
            assertEquals("às $hora min", esperado, HoraDormir.dentroNoDia(6, hora, emptyList(), padrao))
            assertEquals("às $hora min (sem dia)", esperado, HoraDormir.dentro(hora, padrao.inicio, padrao.fim))
        }
    }

    @Test fun sextaTardeContinuaNoSabadoDeMadrugadaMesmoComSabadoDiferente() {
        // Sexta 22:00-08:00; sábado livre. Sexta 23:00 e sábado 07:59 estão dentro; sábado 08:00 já não.
        val dias = MutableList<HoraDormir.Janela?>(7) { null }
        dias[5] = HoraDormir.Janela(22 * 60, 8 * 60)   // sexta
        dias[6] = HoraDormir.Janela(0, 0)              // sábado livre
        assertTrue(HoraDormir.dentroNoDia(5, min(23, 0), dias, padrao))
        assertTrue("madrugada de sábado ainda é da sexta", HoraDormir.dentroNoDia(6, min(7, 59), dias, padrao))
        assertFalse(HoraDormir.dentroNoDia(6, min(8, 0), dias, padrao))
        assertFalse("sábado à noite é livre", HoraDormir.dentroNoDia(6, min(23, 0), dias, padrao))
        // Domingo volta ao padrão: a madrugada de domingo NÃO herda de sábado (livre).
        assertFalse(HoraDormir.dentroNoDia(0, min(3, 0), dias, padrao))
    }

    @Test fun tempoDeTelaZeraNoDiaSeguinteEPerdeOExtraDeOntem() {
        val ontem = 20261203; val hoje = 20261204
        var e = TempoTela.Estado(ontem, 0L, 0)
        e = TempoTela.darMais(e, ontem)                       // +30 com o PIN, só para ontem
        e = TempoTela.somar(e, ontem, 60_000L)
        assertEquals(30, e.extraMin)
        assertEquals((120 + 30) * 60_000L - 60_000L, TempoTela.restanteMs(e, ontem, 120))
        // Virou o dia: usado e extra voltam a zero, a cota é a cheia.
        assertEquals(120 * 60_000L, TempoTela.restanteMs(e, hoje, 120))
        assertFalse(TempoTela.acabou(e, hoje, 120))
        val h = TempoTela.somar(e, hoje, 30_000L)
        assertEquals(TempoTela.Estado(hoje, 30_000L, 0), h)
    }

    @Test fun acabarBloqueiaEDarMaisReabre() {
        val d = 20261204
        var e = TempoTela.Estado(d, 0L, 0)
        repeat(60) { e = TempoTela.somar(e, d, TempoTela.MAX_PASSO_MS) }   // 60 x 90 s = 90 min
        assertFalse(TempoTela.acabou(e, d, 90 + 1))
        assertTrue(TempoTela.acabou(e, d, 90))
        e = TempoTela.darMais(e, d)
        assertFalse(TempoTela.acabou(e, d, 90))
        assertEquals(TempoTela.EXTRA_MIN * 60_000L, TempoTela.restanteMs(e, d, 90))
    }

    @Test fun diaDaContaSegueOFusoDaTv() {
        // O mesmo instante é dias diferentes em fusos diferentes: a conta usa Calendar.getInstance() (fuso da TV).
        // 2026-12-04 02:30 UTC = 2026-12-03 23:30 em São Paulo (UTC-3).
        val instante = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(2026, Calendar.DECEMBER, 4, 2, 30) }.timeInMillis
        fun dia(tz: String) = Calendar.getInstance(TimeZone.getTimeZone(tz)).apply { timeInMillis = instante }
            .let { it.get(Calendar.YEAR) * 10000 + (it.get(Calendar.MONTH) + 1) * 100 + it.get(Calendar.DAY_OF_MONTH) }
        assertEquals(20261203, dia("America/Sao_Paulo"))
        assertEquals(20261204, dia("UTC"))
        // E o código de produção usa exatamente essa conta no fuso padrão da TV (sem fuso fixo no código).
        val src = CodeSource.file("TempoTelaTv.kt").readText()
        assertTrue(src.contains("Calendar.getInstance().apply { timeInMillis = t }"))
        assertFalse("sem fuso fixo", src.contains("TimeZone.getTimeZone"))
    }
}
