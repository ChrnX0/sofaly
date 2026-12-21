package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.SemSinalFim
import br.paulo.tvlauncher.player.SemSinalFim.Destino
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sala, 08/12/2026: canal 1 quebrado no provedor não pode deixar a TV parada em "sem sinal" para sempre. */
class SemSinalFimTest {
    @Test fun temCanalQueTocou_vaiParaEle() =
        assertEquals(Destino.Trocar("2"), SemSinalFim.decidir("1", "2", ultimoLiberado = true, aindaSemSinal = true))

    @Test fun nenhumTocou_sai() =
        assertEquals(Destino.Sair, SemSinalFim.decidir("1", null, ultimoLiberado = false, aindaSemSinal = true))

    @Test fun oUltimoeoMesmoQueFalhou_sai() =
        assertEquals(Destino.Sair, SemSinalFim.decidir("2", "2", ultimoLiberado = true, aindaSemSinal = true))

    @Test fun ultimoBloqueadoPeloControleParental_sai() =
        assertEquals(Destino.Sair, SemSinalFim.decidir("1", "2", ultimoLiberado = false, aindaSemSinal = true))

    @Test fun jaMudouDeCanalOuTocou_ficaQuieto() =
        assertEquals(Destino.Ficar, SemSinalFim.decidir("1", "2", ultimoLiberado = true, aindaSemSinal = false))

    @Test fun osDoisFinaisDoErroChamamAEspera() {
        val src = CodeSource.file("PlayerLiveEvents.kt").readText()
        assertEquals("os dois finais de 'sem sinal' agendam a saída", 2, Regex("depoisDoSemSinal\\(c\\)").findAll(src).count())
        assertTrue("só um canal que tocou vira destino", src.contains("if (arquivo == null && !deGravacao) ultimoQueToca = atual"))
    }

    @Test fun aCaixaDeFalhaFechaAntesDeTrocarOuSair() {
        val f = CodeSource.file("PlayerShortGuide.kt").readText()
        assertTrue(f.contains("caixaFalha?.dismiss()"))
        assertTrue(CodeSource.file("PlayerChannelInfo.kt").readText().contains("caixaFalha = FalhasTv.mostrar("))
    }

    @Test
    fun oAvisoDaTrocaSobreviveAoCanalNovoComecar() {
        // Sala 08/12: o aviso "X caiu. Tocando Y no lugar." sumia no STATE_READY; a reserva já protegia com avisoReservaAte.
        val t = CodeSource.file("PlayerShortGuide.kt").readText()
        val corpo = t.substringAfter("fun PlayerActivity.depoisDoSemSinal")
        assertTrue(corpo.contains("avisoReservaAte ="))
    }
}
