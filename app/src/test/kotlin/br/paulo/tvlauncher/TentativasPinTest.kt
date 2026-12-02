package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.TentativasPin
import br.paulo.tvlauncher.family.TentativasPin.Agora
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** player-11: erros do PIN guardados, com bloqueio crescente. */
class TentativasPinTest {
    private val t0 = 1_000_000_000L
    private val dia = 24 * 3_600_000L

    /** Agora no boot [boot], [ms] depois do início do teste: hora da TV e elapsedRealtime andando juntos. */
    private fun em(ms: Long, boot: Int = 3) = Agora(t0 + ms, 500_000L + ms, boot)

    @Test fun cincoErrosBloqueiamECresce() {
        var e = TentativasPin.Estado()
        repeat(4) { e = TentativasPin.errou(e, em(0)) }
        assertEquals(0L, TentativasPin.espera(e, em(0)))
        e = TentativasPin.errou(e, em(0))
        assertEquals(60_000L, TentativasPin.espera(e, em(0)))
        e = TentativasPin.errou(e, em(60_000))
        assertEquals(120_000L, TentativasPin.espera(e, em(60_000)))
        repeat(20) { e = TentativasPin.errou(e, em(60_000)) }
        assertEquals(TentativasPin.ESPERA_MAX_MS, TentativasPin.espera(e, em(60_000)))   // teto de 1 h
    }

    @Test fun acertoEDiaSemErroZeram() {
        var e = TentativasPin.Estado()
        repeat(6) { e = TentativasPin.errou(e, em(0)) }
        assertEquals(TentativasPin.Estado(), TentativasPin.acertou())
        assertEquals(0L, TentativasPin.espera(e, em(TentativasPin.ESQUECER_MS + 1)))
        assertEquals(1, TentativasPin.errou(e, em(TentativasPin.ESQUECER_MS + 1)).erros)
    }

    @Test fun relogioQueVoltouNaoPrendeParaSempre() {
        var e = TentativasPin.Estado()
        repeat(15) { e = TentativasPin.errou(e, em(0)) }
        // A hora da TV voltou 10 dias: a espera anda pelo elapsedRealtime, não por ela.
        assertTrue(TentativasPin.espera(e, Agora(t0 - 10 * dia, 500_000L, 3)) <= TentativasPin.ESPERA_MAX_MS)
        assertEquals(1, TentativasPin.minutos(10_000))
        assertEquals(2, TentativasPin.minutos(61_000))
    }

    /** Revisão de 02/12/2026: o PIN da família passa, mas não zera os erros feitos contra o PIN dos pais. */
    @Test fun pinDaFamiliaNaoZeraOsErrosDoPinDosPais() {
        var e = TentativasPin.Estado()
        repeat(4) { e = TentativasPin.conferido(e, em(0), pinDosPais = false, pinDaFamilia = false) }
        val antes = e
        e = TentativasPin.conferido(e, em(1_000), pinDosPais = false, pinDaFamilia = true)
        assertEquals(antes, e)
        e = TentativasPin.conferido(e, em(2_000), pinDosPais = false, pinDaFamilia = false)
        assertEquals(5, e.erros)
        assertEquals(60_000L, TentativasPin.espera(e, em(2_000)))   // o 5º erro bloqueia mesmo com o acerto da família no meio
        assertEquals(TentativasPin.Estado(), TentativasPin.conferido(e, em(70_000), pinDosPais = true, pinDaFamilia = false))
    }

    /** Revisão de 02/12/2026: adiantar a data (sem Device Owner) não acaba a espera nem faz esquecer os erros. */
    @Test fun dataAdiantadaNaoContaComoTempo() {
        var e = TentativasPin.Estado()
        repeat(TentativasPin.ERROS_LIVRES + 5) { e = TentativasPin.errou(e, em(0)) }   // 32 min de espera
        val pulo = Agora(t0 + 3 * dia, 500_000L + 10_000L, 3)   // 10 s depois, com a data 3 dias à frente
        assertEquals(32 * 60_000L - 10_000L, TentativasPin.espera(e, pulo))
        assertEquals(e.erros + 1, TentativasPin.errou(e, pulo).erros)   // nem esquece os erros
        // O tempo de verdade (elapsedRealtime) acaba a espera, com a data para trás ou para frente.
        assertEquals(0L, TentativasPin.espera(e, Agora(t0 - dia, 500_000L + 32 * 60_000L, 3)))
    }

    /** Depois de reiniciar a TV: a espera ativa recomeça inteira do boot e o dia sem errar volta a contar do boot. */
    @Test fun reiniciarRecomecaAEsperaDoBoot() {
        var e = TentativasPin.Estado()
        repeat(TentativasPin.ERROS_LIVRES + 1) { e = TentativasPin.errou(e, em(0)) }   // 2 min
        // Pela conta de boots (o elapsedRealtime de agora já passou da marca) e pelo elapsedRealtime que voltou.
        for (depois in listOf(Agora(t0 + 2 * dia, 600_000L, 4), Agora(t0 + 2 * dia, 30_000L, 0), Agora(t0 + 2 * dia, 30_000L, 3))) {
            assertEquals(120_000L - depois.elapsed.coerceAtMost(120_000L), TentativasPin.espera(e, depois))
            assertEquals(e.erros + 1, TentativasPin.errou(e, depois).erros)   // a data 2 dias à frente não faz esquecer
        }
        val logoDepois = Agora(t0 + 2 * dia, 30_000L, 4)
        assertEquals(90_000L, TentativasPin.espera(e, logoDepois))
        // No boot novo, 24 h de elapsedRealtime sem errar esquecem.
        assertEquals(1, TentativasPin.errou(e, Agora(t0 + 3 * dia, TentativasPin.ESQUECER_MS + 1, 4)).erros)
        // Errou de novo depois do boot: o estado novo é deste boot.
        val novo = TentativasPin.errou(e, logoDepois)
        assertEquals(4, novo.boot)
        assertEquals(30_000L, novo.elapsedErro)
        assertEquals(240_000L, TentativasPin.espera(novo, logoDepois))
    }

    /** Preferência gravada por uma versão anterior (só a hora da TV): ainda vale, como antes. */
    @Test fun estadoAntigoAindaVale() {
        val antigo = TentativasPin.Estado(erros = 6, bloqueadoAte = t0 + 120_000L, ultimoErro = t0)
        assertEquals(-1L, antigo.elapsedErro)
        assertEquals(120_000L, TentativasPin.espera(antigo, em(0)))
        assertEquals(60_000L, TentativasPin.espera(antigo, em(60_000)))
        assertEquals(TentativasPin.ESPERA_MAX_MS, TentativasPin.espera(antigo.copy(bloqueadoAte = t0 + 10 * dia), em(0)))
        assertEquals(7, TentativasPin.errou(antigo, em(1_000)).erros)
        assertEquals(1, TentativasPin.errou(antigo, em(TentativasPin.ESQUECER_MS + 1)).erros)
        // O erro seguinte já grava o formato novo (elapsedRealtime e boot).
        val novo = TentativasPin.errou(antigo, em(1_000))
        assertEquals(501_000L, novo.elapsedErro)
        assertEquals(3, novo.boot)
    }
}
