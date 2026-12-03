package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.weather.TomorrowLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A previsão de amanhã na ilha, à noite (TomorrowLine, estruturação 03/12/2026). */
class TomorrowLineTest {
    private val agora = 1_764_800_000_000L

    @Test fun soDepoisDasSeisDaTardeEComPrevisaoRecente() {
        assertFalse(TomorrowLine.mostrar(17, agora - 60_000, agora))
        assertTrue(TomorrowLine.mostrar(18, agora - 60_000, agora))
        assertTrue(TomorrowLine.mostrar(23, agora - TomorrowLine.VALIDADE_MS, agora))
        assertFalse("velha demais", TomorrowLine.mostrar(20, agora - TomorrowLine.VALIDADE_MS - 1, agora))
        assertFalse("nunca buscou", TomorrowLine.mostrar(20, 0, agora))
        assertFalse("relógio voltou", TomorrowLine.mostrar(20, agora + 60_000, agora))
    }

    @Test fun textoComChuvaSoQuandoProvavel() {
        val pct = { p: Int -> "$p%" }
        assertEquals("Amanhã · Chuva fraca, 24° / 16° · 70%", TomorrowLine.texto("Amanhã", "Chuva fraca", 24, 16, 70, pct))
        assertEquals("Amanhã · Limpo, 30° / 18°", TomorrowLine.texto("Amanhã", "Limpo", 30, 18, 10, pct))
        assertEquals("Tomorrow · 30° / 18°", TomorrowLine.texto("Tomorrow", " ", 30, 18, 0, pct))
        assertEquals("o detalhe fica depois do primeiro ·", "Amanhã" to "Chuva fraca, 24° / 16° · 70%",
            BarraIlha.tituloEDetalhe(TomorrowLine.texto("Amanhã", "Chuva fraca", 24, 16, 70, pct)))
    }

    @Test fun amanhaEhOUltimoDaFilaENaoTomaLugar() {
        val so = BarraIlha.fila(BarraIlha.Estado(amanha = "Amanhã · 24° / 16°"))
        assertEquals(listOf(BarraIlha.Tipo.AMANHA), so.map { it.tipo })
        val cheia = BarraIlha.fila(BarraIlha.Estado(timer = "5:00", recado = "Recado", contagem = "Natal · 22 dias", amanha = "Amanhã · 24° / 16°"))
        assertFalse(cheia.any { it.tipo == BarraIlha.Tipo.AMANHA })
        assertEquals(BarraIlha.Ponto.CALMO, BarraIlha.ponto(so))
        assertEquals("clima", BarraIlha.corDoPonto(BarraIlha.Tipo.AMANHA))
    }
}
