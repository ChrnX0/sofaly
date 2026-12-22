package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #714 (22/12/2026): as duas contagens de quadros guardadas lado a lado, sem mudar nenhuma decisão. */
class RoundLogTest {
    private fun rodada(at: Long, perdidos: Int? = 42) = RoundLog.Round(at, 600, 510, perdidos, 75, 9_640, 12, "ECONOMICO", "ok", false)

    @Test fun vaiEVolta() {
        for (r in listOf(rodada(1L), rodada(2L, null), rodada(3L).copy(state = "no_display", test = true)))
            assertEquals(r, RoundLog.parse(RoundLog.line(r)))
    }

    @Test fun guardaSoAsUltimas() {
        var s = ""
        for (i in 1..RoundLog.KEEP + 5) s = RoundLog.add(s, rodada(i.toLong()))
        val l = RoundLog.read(s)
        assertEquals(RoundLog.KEEP, l.size)
        assertEquals(6L, l.first().at); assertEquals(RoundLog.KEEP + 5L, l.last().at)
    }

    @Test fun linhaEstragadaNaoPerdeAsOutras() {
        val s = RoundLog.add(RoundLog.add("", rodada(1L)) + "\nlixo|2", rodada(3L))
        assertEquals(listOf(1L, 3L), RoundLog.read(s).map { it.at })
        assertNull(RoundLog.parse(""))
    }

    @Test fun jsonDaMaisNovaComAsDuasContagens() {
        val j = RoundLog.json(RoundLog.add(RoundLog.add("", rodada(1L, null)), rodada(2L))).getJSONArray("rounds")
        val nova = j.getJSONObject(0)
        assertEquals(2L, nova.getLong("at"))
        assertEquals(85.0, nova.getDouble("slow_pct"), 0.0); assertEquals(7.0, nova.getDouble("missed_pct"), 0.0)
        assertEquals(9.6, nova.getDouble("issue_ms"), 0.0)
        assertTrue("sem o prazo do Android fica vazio, não zero", j.getJSONObject(1).isNull("missed_pct"))
    }

    /** O prazo do Android só é gravado: alarme, juiz do movimento e lições seguem pela régua de hoje. */
    @Test fun oPrazoNaoDecideNada() {
        val tv = CodeSource.file("DesempenhoTv.kt").readText()
        assertTrue("onPublish(ObserverCore.Signal.SLOW_FRAMES_PCT, pct)" in tv)
        assertTrue("val pct = obsLentos * 100L / obsQuadros" in tv)
        assertFalse(Regex("""(pesado|Round|onPublish)\([^\n]*obsPerdidos""").containsMatchIn(tv.replace("RoundLog.Round(", "")))
    }
}
