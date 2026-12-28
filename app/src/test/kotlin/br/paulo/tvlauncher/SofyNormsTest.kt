package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.SofyBus
import br.paulo.tvlauncher.observer.SofyNorms
import br.paulo.tvlauncher.observer.SofyNorms.Day
import br.paulo.tvlauncher.observer.SofyNorms.Kind
import br.paulo.tvlauncher.observer.SofyRepair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Padrões da casa (plano D, passo 2): a Sofy aprende o normal sozinha e acusa quando ele quebra. */
class SofyNormsTest {
    private fun book(vararg days: Day) = days.fold(SofyNorms.Book()) { b, d -> SofyNorms.record(b, d) }
    private fun days(n: Int, f: (Int) -> Map<String, Double>) = (1..n).map { Day(it, f(it)) }.toTypedArray()

    @Test fun antesDeSeteDiasNaoAcusaNada() {
        val b = book(*days(6) { mapOf("count.network.drop.fail" to 0.0) })
        assertTrue(SofyNorms.check(b, Day(7, mapOf("count.network.drop.fail" to 50.0))).isEmpty())
    }

    @Test fun falhaMuitoAcimaDoNormalViraPico() {
        val b = book(*days(10) { mapOf("count.player.open.fail" to (it % 2).toDouble()) })
        val f = SofyNorms.check(b, Day(11, mapOf("count.player.open.fail" to 9.0)))
        assertEquals(listOf(Kind.SPIKE), f.map { it.kind })
        assertTrue(SofyNorms.check(b, Day(11, mapOf("count.player.open.fail" to 2.0))).isEmpty())
    }

    @Test fun algoQueAconteciaTodoDiaEParouViraSilencio() {
        val b = book(*days(10) { mapOf("count.update.check.ok" to 4.0, "count.sofy.tick.ok" to 20.0) })
        val f = SofyNorms.check(b, Day(11, mapOf("count.sofy.tick.ok" to 21.0)))   // update.check sumiu (= 0)
        assertEquals(listOf("SILENT:count.update.check.ok"), f.map { it.id })
    }

    @Test fun medidaForaDaFaixa() {
        val b = book(*days(10) { mapOf("home.ms" to 900.0 + it * 10) })
        assertEquals(listOf(Kind.OUT_OF_RANGE), SofyNorms.check(b, Day(11, mapOf("home.ms" to 4000.0))).map { it.kind })
        assertTrue(SofyNorms.check(b, Day(11, mapOf("home.ms" to 1000.0))).isEmpty())
    }

    @Test fun duasCoisasQueAndavamJuntasSeSeparam() {
        // 8 dias com o despertador tocando e a TV ligando; 2 dias sem nenhum dos dois. Hoje tocou e a TV não ligou.
        val b = book(*days(10) { if (it <= 8) mapOf("count.alarm.fired.ok" to 1.0, "count.house.tv_wake.ok" to 1.0) else emptyMap() })
        val f = SofyNorms.check(b, Day(11, mapOf("count.alarm.fired.ok" to 1.0)))
        assertEquals(listOf("PAIR_BROKEN:count.alarm.fired.ok=>count.house.tv_wake.ok"), f.map { it.id })
    }

    @Test fun oQueAPropriaSofyAnotaNaoFormaPar() {
        // #2286: backup e experimento noturno são alarmes independentes; vieram juntos por acaso.
        val b = book(*days(10) { if (it <= 8) mapOf("count.backup.night_backup.ok" to 1.0, "count.sofy.experiment_night.ok" to 1.0) else emptyMap() })
        assertTrue(SofyNorms.check(b, Day(11, mapOf("count.backup.night_backup.ok" to 1.0))).isEmpty())
        assertTrue(SofyNorms.check(b, Day(11, mapOf("count.sofy.experiment_night.ok" to 1.0))).isEmpty())
    }

    @Test fun falhaQueParouNaoESilencio() {
        // #1443: a falha de todo dia sumiu; isso é bom.
        val b = book(*days(10) { mapOf("count.device.audio_route.fail" to 28.0) })
        assertTrue(SofyNorms.check(b, Day(11, emptyMap())).isEmpty())
    }

    @Test fun tresDiasSeguidosViramONovoNormalEElaCala() {
        var b = book(*days(10) { mapOf("count.update.check.ok" to 4.0) })
        var accepted = emptyList<SofyNorms.Finding>()
        for (d in 11..13) {
            val day = Day(d, emptyMap())
            val f = SofyNorms.check(b, day)
            assertEquals("dia $d", 1, f.size)
            val (s, nn) = SofyNorms.settle(b, d, f)
            b = SofyNorms.record(s, day); accepted = nn
        }
        assertEquals(listOf("SILENT:count.update.check.ok"), accepted.map { it.id })
        assertTrue(SofyNorms.check(b, Day(14, emptyMap())).isEmpty())
    }

    @Test fun livroVoltaIgualDoJson() {
        val b = SofyNorms.settle(book(*days(3) { mapOf("count.a.b.ok" to it.toDouble(), "x" to 1.5) }), 3,
            listOf(SofyNorms.Finding(Kind.SPIKE, "k", "d"))).first.copy(accepted = mapOf("SILENT:z" to 2))
        assertEquals(b, SofyNorms.fromJson(SofyNorms.toJson(b)))
        assertEquals(SofyNorms.Book(), SofyNorms.fromJson("lixo"))
    }

    @Test fun contaPorFonteTipoEResultado() {
        val ev = listOf(SofyBus.Event(10, SofyBus.Source.NETWORK, "drop", ok = false), SofyBus.Event(20, SofyBus.Source.NETWORK, "drop", ok = false),
            SofyBus.Event(30, SofyBus.Source.ALARM, "fired"), SofyBus.Event(99, SofyBus.Source.ALARM, "fired"))
        assertEquals(mapOf("count.network.drop.fail" to 2.0, "count.alarm.fired.ok" to 1.0), SofyNorms.countsOf(ev, 0, 50))
    }

    @Test fun licoesDaCacaNaoEntramNosPadroes() {
        // Caça 02/12/2026: a lição em sombra contada aqui virava pico ("4 hoje; o normal é 0"), Diário e caso INCOHERENT.
        val ev = listOf(SofyBus.Event(10, SofyBus.Source.SOFY, "lesson_image_memory_high", ok = false),
            SofyBus.Event(11, SofyBus.Source.SOFY, "lesson_image_memory_high", ok = false),
            SofyBus.Event(12, SofyBus.Source.SOFY, "self_defect", ok = false),
            SofyBus.Event(13, SofyBus.Source.HOUSE, "lesson_x", ok = false))
        assertEquals(mapOf("count.sofy.self_defect.fail" to 1.0, "count.house.lesson_x.fail" to 1.0), SofyNorms.countsOf(ev, 0, 50))
    }

    /** #2428 (Sala, 28/12/2026): 4 avisos que sumiram sozinhos viraram "4 hoje; o normal da casa é 0" e um caso. */
    @Test fun notasDoPlacarDelaNaoSaoFalha() {
        val ev = (1L..4L).map { SofyBus.Event(it, SofyBus.Source.SOFY, "score_tell", ok = false) } +
            SofyBus.Event(5, SofyBus.Source.SOFY, "score_prewarm", ok = true) + SofyBus.Event(6, SofyBus.Source.NETWORK, "drop", ok = false)
        val hoje = SofyNorms.countsOf(ev, 0, 50)
        assertEquals(mapOf("count.network.drop.fail" to 1.0), hoje)
        // A história e o dia pela metade gravados pela versão anterior ainda têm as notas: nem pico, nem "peça parada".
        val b = book(*days(10) { mapOf("count.sofy.score_tell.fail" to 0.0, "count.sofy.score_prewarm.ok" to 3.0) })
        assertEquals(emptyList<String>(), SofyNorms.check(b, Day(11, hoje)).map { it.id })
        assertEquals(emptyList<String>(), SofyNorms.check(b, Day(11, mapOf("count.sofy.score_tell.fail" to 4.0))).map { it.id })
    }

    @Test fun quebraDoNormalVaiParaAIAENaoParaFerramentaCega() {
        val c = SofyRepair.onSignal(emptyList(), SofyRepair.Signal(SofyRepair.Type.INCOHERENT, "norm:count.player.open.fail", 1)).single()
        assertEquals(listOf(SofyRepair.Tool.ASK_AI, SofyRepair.Tool.REPORT), SofyRepair.candidates(c))
    }

    @Test fun diaEstragadoNaoApagaAHistoria() {
        val texto = """{"days":[{"d":1,"v":{"count.a":2}},{"v":{"count.a":3}},{"d":3,"v":{"count.a":"x","count.b":1}}],""" +
            """"streak":{"k1":[2,5],"k2":"lixo"},"accepted":{"k1":7,"k2":"lixo"}}"""
        val b = SofyNorms.fromJson(texto)
        assertEquals(listOf(Day(1, mapOf("count.a" to 2.0)), Day(3, mapOf("count.b" to 1.0))), b.days)
        assertEquals(mapOf("k1" to (2 to 5)), b.streak)
        assertEquals(mapOf("k1" to 7), b.accepted)
    }

    @Test fun diaDeAtualizacaoPulaPairBrokenMasMantemSpike() {
        // #2286 / #1443: atualização reinicia o app e pode separar pares noturnos (ex.: backup + desligamento sozinho),
        // mas um pico real de falha continua sendo acusado.
        val b = book(*days(10) {
            if (it <= 8) mapOf("count.backup.night_backup.ok" to 1.0, "count.house.auto_off.ok" to 1.0, "count.player.open.fail" to 0.0)
            else mapOf("count.player.open.fail" to 0.0)
        })
        val semUpdate = SofyNorms.check(b, Day(11, mapOf("count.backup.night_backup.ok" to 1.0, "count.player.open.fail" to 0.0)))
        assertEquals(listOf("PAIR_BROKEN:count.backup.night_backup.ok=>count.house.auto_off.ok"), semUpdate.map { it.id })

        val comUpdate = SofyNorms.check(b, Day(11, mapOf("count.backup.night_backup.ok" to 1.0, "count.player.open.fail" to 0.0)), afterUpdate = true)
        assertTrue("em dia de atualização PAIR_BROKEN não deve disparar falso alarme", comUpdate.isEmpty())

        val comUpdateESpike = SofyNorms.check(b, Day(11, mapOf("count.backup.night_backup.ok" to 1.0, "count.player.open.fail" to 9.0)), afterUpdate = true)
        assertEquals("pico real de falha continua acusado mesmo em dia de atualização", listOf(Kind.SPIKE), comUpdateESpike.map { it.kind })
    }

    @Test fun droppedDaysCobreLacunaEntreDiaVistoEPrimeiroEvento() {
        assertEquals(10..12, SofyNorms.droppedDays(10, 12))
        assertEquals(12..12, SofyNorms.droppedDays(12, 12))
        assertEquals(10..10, SofyNorms.droppedDays(12, 10))
        // Lacuna enorme fica limitada a KEEP_DAYS.
        assertEquals(71..100, SofyNorms.droppedDays(1, 100))
    }
}
