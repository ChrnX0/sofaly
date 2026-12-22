package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.Home
import br.paulo.tvlauncher.privilege.SaudeRegras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaudeAcessoTest {
    private val min = 60_000L
    private val limite = 30 * min
    private val intervalo = 6 * 60 * min

    @Test fun quedaComecaNaPrimeiraFalhaENaoReiniciaNasSeguintes() {
        var i = SaudeRegras.observar(SaudeRegras.Item(), true, 0)
        i = SaudeRegras.observar(i, false, 10 * min)
        assertEquals(10 * min, i.foraDesde)
        i = SaudeRegras.observar(i, false, 20 * min)
        assertEquals(10 * min, i.foraDesde)   // continua a mesma queda
        i = SaudeRegras.observar(i, true, 25 * min)
        assertEquals(true, i.ok)
        assertEquals(SaudeRegras.Item(), SaudeRegras.observar(i, null, 30 * min))   // desligado = neutro
    }

    @Test fun avisaSoDepoisDoLimiteEUmaVezPorQueda() {
        val fora = SaudeRegras.Item(ok = false, foraDesde = 0)
        assertFalse(SaudeRegras.precisaAvisar(fora, limite - 1, limite, 0, 1_000, intervalo))
        assertTrue(SaudeRegras.precisaAvisar(fora, limite, limite, 0, 1_000, intervalo))
        assertFalse(SaudeRegras.precisaAvisar(fora.copy(avisado = true), limite * 3, limite, 0, 1_000, intervalo))
        // No ar ou desligado: nunca avisa.
        assertFalse(SaudeRegras.precisaAvisar(SaudeRegras.Item(ok = true), limite * 3, limite, 0, 1_000, intervalo))
        assertFalse(SaudeRegras.precisaAvisar(SaudeRegras.Item(), limite * 3, limite, 0, 1_000, intervalo))
    }

    @Test fun quedaDeAntesDeDormirNaoAvisaAoLigarATv() {
        // Caiu às 23h (foraDesde = 0); a TV dormiu 8 h e acordou agora: o tempo fora só conta desde que a tela acendeu.
        val fora = SaudeRegras.Item(ok = false, foraDesde = 0)
        val acordou = 8 * 60 * min
        assertFalse(SaudeRegras.precisaAvisar(fora, acordou + 2_000, limite, 0, 1_000, intervalo, acordou))
        assertFalse(SaudeRegras.precisaAvisar(fora, acordou + limite - 1, limite, 0, 1_000, intervalo, acordou))
        // Continua fora depois de [limite] com a tela acesa: aí sim.
        assertTrue(SaudeRegras.precisaAvisar(fora, acordou + limite, limite, 0, 1_000, intervalo, acordou))
        // Tela apagada (Long.MAX_VALUE): nunca.
        assertFalse(SaudeRegras.precisaAvisar(fora, acordou + limite, limite, 0, 1_000, intervalo, Long.MAX_VALUE))
    }

    @Test fun quedaNovaDepoisDeVoltarAvisaDeNovoMasRespeitaOIntervalo() {
        var i = SaudeRegras.Item(ok = false, foraDesde = 0, avisado = true)
        i = SaudeRegras.observar(i, true, 40 * min)
        i = SaudeRegras.observar(i, false, 50 * min)
        assertFalse(i.avisado)
        val ultimoAviso = 1_000_000L
        // 1 h depois do último aviso (mesmo com o launcher reiniciado): ainda não.
        assertFalse(SaudeRegras.precisaAvisar(i, 50 * min + limite, limite, ultimoAviso, ultimoAviso + 60 * min, intervalo))
        assertTrue(SaudeRegras.precisaAvisar(i, 50 * min + limite, limite, ultimoAviso, ultimoAviso + intervalo, intervalo))
        // Relógio voltou para trás (acerto de hora): não trava o aviso para sempre.
        assertTrue(SaudeRegras.precisaAvisar(i, 50 * min + limite, limite, ultimoAviso, ultimoAviso - 5_000, intervalo))
    }

    @Test fun soAvisaComANossaHomeNaFrente() {
        val p = "br.paulo.tvlauncher"
        assertTrue(SaudeRegras.lugarSeguro(p, "$p.MainActivity", p))
        assertFalse(SaudeRegras.lugarSeguro(p, "$p.PlayerActivity", p))   // o nosso player é vídeo
        assertFalse(SaudeRegras.lugarSeguro("com.netflix.ninja", "com.netflix.ninja.MainActivity", p))
        assertFalse(SaudeRegras.lugarSeguro(Home.LAUNCHERX, "x", p))
        assertFalse(SaudeRegras.lugarSeguro(null, null, p))
        // Pacote novo (19/11/2026): a classe continua no namespace do código.
        val n = "tv.sofaly.launcher"
        assertTrue(SaudeRegras.lugarSeguro(n, "br.paulo.tvlauncher.MainActivity", n))
        assertFalse(SaudeRegras.lugarSeguro(n, "$n.MainActivity", n))
    }

    @Test fun jsonDoItem() {
        val o = SaudeRegras.jsonItem(SaudeRegras.Item(ok = false, foraDesde = 0), 45 * min, esperado = true)
        assertEquals("fora", o.getString("estado"))
        assertEquals(45, o.getLong("foraHaMin"))
        assertEquals("ok", SaudeRegras.jsonItem(SaudeRegras.Item(ok = true), 0, esperado = true).getString("estado"))
        assertFalse(SaudeRegras.jsonItem(SaudeRegras.Item(), 0, esperado = false).has("foraHaMin"))
    }

    /** Sala 22/12/2026: o processo acabou de subir e o MCP disse "desligado" com o shell e o túnel funcionando. */
    @Test fun semLeituraAindaNaoEDesligado() {
        val semLeitura = SaudeRegras.Item()
        assertEquals("ainda_nao_medido", SaudeRegras.estado(semLeitura, esperado = true))
        assertEquals("desligado", SaudeRegras.estado(semLeitura, esperado = false))
        // Já medido: a leitura vale, esperado ou não.
        assertEquals("ok", SaudeRegras.estado(SaudeRegras.observar(semLeitura, true, 0), esperado = false))
        assertEquals("fora", SaudeRegras.estado(SaudeRegras.observar(semLeitura, false, 0), esperado = true))
    }

    /** Sala 25/11/2026: fora desde 6h19, launcher reinstalado às 7h26; o aviso dizia "caiu há 1 min". A hora guardada vence. */
    @Test fun minutosForaSobreviveAoLauncherReiniciar() {
        assertEquals(67, SaudeRegras.minutosFora(memoriaMs = 30_000, guardadoMs = 67 * 60_000L))
        assertEquals(12, SaudeRegras.minutosFora(memoriaMs = 12 * 60_000L, guardadoMs = 0))
        assertEquals(1, SaudeRegras.minutosFora(0, 0))
    }
}
