package br.paulo.tvlauncher

import br.paulo.tvlauncher.panel.TodayRules
import br.paulo.tvlauncher.panel.TodayRules.Alvo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Hoje na TV" (15/12/2026): as regras puras do que o celular vê e do que pode abrir na TV. */
class TodayRulesTest {
    @Test fun alvoSoAceitaOsQuatroTipos() {
        assertEquals(Alvo.Tv, TodayRules.alvo("tv"))
        assertEquals(Alvo.Serie, TodayRules.alvo("serie"))
        assertEquals(Alvo.Filme, TodayRules.alvo("filme"))
        assertEquals(Alvo.App("com.exemplo"), TodayRules.alvo("app:com.exemplo"))
        assertNull(TodayRules.alvo("app:"))
        assertNull(TodayRules.alvo("app:   "))
        assertNull(TodayRules.alvo(null))
        assertNull(TodayRules.alvo("shell"))
    }

    @Test fun continuarMaisRecentePrimeiroEEmpateMantemOrdem() {
        fun c(id: String, q: Long) = TodayRules.Continuar(id, "tv", id, "", null, q)
        val r = TodayRules.ordenar(listOf(c("a", 10), c("b", 30), c("c", 10)))
        assertEquals(listOf("b", "a", "c"), r.map { it.id })
    }

    @Test fun programaAgoraPegaOQueEstaNoAr() {
        val p = listOf(Triple(0L, 100L, "Antes"), Triple(100L, 200L, ""), Triple(100L, 200L, "Agora"))
        assertEquals("Agora", TodayRules.programaAgora(p, 150)?.third)
        assertEquals("Antes", TodayRules.programaAgora(p, 0)?.third)
        assertNull(TodayRules.programaAgora(p, 200))
    }

    @Test fun progressoDoProgramaLimitadoESemProgramaLongo() {
        assertEquals(0.5f, TodayRules.progressoPrograma(0, 100, 50, 1000)!!, 0.001f)
        assertEquals(1f, TodayRules.progressoPrograma(0, 100, 500, 1000)!!, 0.001f)
        assertEquals(0f, TodayRules.progressoPrograma(100, 200, 0, 1000)!!, 0.001f)
        assertNull(TodayRules.progressoPrograma(100, 100, 100, 1000))
        assertNull(TodayRules.progressoPrograma(0, 5000, 10, 1000))
    }

    @Test fun ilhaDoConvidadoNaoMostraCompromissos() {
        assertTrue(TodayRules.ilhaPodeVer("clima", convidado = true))
        assertTrue(TodayRules.ilhaPodeVer("agenda", convidado = false))
        assertFalse(TodayRules.ilhaPodeVer("agenda", convidado = true))
    }

    @Test fun frequenciaLidaComTextoRuim() {
        assertEquals(2.5 to 99L, TodayRules.frequencia("2.5;99"))
        assertEquals(0.0 to 0L, TodayRules.frequencia("x;y"))
        assertEquals(0.0 to 0L, TodayRules.frequencia(null))
    }
}
