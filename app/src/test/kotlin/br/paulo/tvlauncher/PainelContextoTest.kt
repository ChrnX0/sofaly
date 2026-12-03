package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.panel.PainelContexto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O painel mostra a MESMA fila da ilha: mesma ordem, mesmas janelas e o mesmo limite (BarraIlha.fila). */
class PainelContextoTest {
    @Test fun filaViraJsonNaOrdemDaIlha() {
        val e = BarraIlha.Estado(
            agenda = "Dentista · 15:00", agendaFaltaMs = 30 * 60_000L,
            tocandoTitulo = "Rádio Mar Azul", tocando = true,
            aniversario = "Aniversário · Ana faz anos hoje")
        val fila = BarraIlha.fila(e)
        val j = PainelContexto.json(fila).getJSONArray("itens")
        assertEquals(fila.size, j.length())
        assertEquals("tocando", j.getJSONObject(0).getString("tipo"))   // a ordem é a da ilha, não a do painel
        assertTrue(j.getJSONObject(0).getBoolean("tocando"))
        assertEquals("Rádio Mar Azul", j.getJSONObject(0).getString("texto"))
        assertEquals("Dentista · 15:00", j.getJSONObject(1).getString("texto"))
        assertFalse(j.getJSONObject(1).getBoolean("atencao"))
    }

    @Test fun semNadaFicaListaVaziaEAtencaoSegueARegra() {
        assertEquals(0, PainelContexto.json(BarraIlha.fila(BarraIlha.Estado())).getJSONArray("itens").length())
        val j = PainelContexto.json(BarraIlha.fila(BarraIlha.Estado(semInternet = "Sem internet"))).getJSONArray("itens")
        assertTrue(j.getJSONObject(0).getBoolean("atencao"))
    }

    @Test fun rotaEJsLigados() {
        assertTrue(CodeSource.file("PainelIdeias.kt").readText().contains("\"contexto\" -> ok(PainelContexto.json(app))"))
        val js = java.io.File(CodeSource.repo, "app/src/main/assets/painel/app.js").readText()
        assertTrue(js.contains("/api/extras/ideias/contexto") && js.contains("textContent = it.texto"))
    }

    /** A cada 30 s o painel pedia o contexto 2x (o atualizarEstado já pede): cada pedido lê a ilha com as MediaSessions. */
    @Test fun contextoPedidoUmaVezPorCiclo() {
        val js = java.io.File(CodeSource.repo, "app/src/main/assets/painel/app.js").readText()
        val estado = js.substringAfter("async function atualizarEstado()").substringBefore("\n}\n")
        assertTrue(estado.contains("atualizarContexto()"))
        val ciclo = js.substringAfter("setInterval(() => {").substringBefore("}, 30000);")
        assertTrue(ciclo.contains("atualizarEstado()"))
        assertFalse("o atualizarEstado já pede o contexto", ciclo.contains("atualizarContexto()"))
    }
}
