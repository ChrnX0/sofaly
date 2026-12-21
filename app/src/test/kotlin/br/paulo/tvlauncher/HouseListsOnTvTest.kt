package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.settings.PickersOnTv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regra do Paulo (14/12/2026): nada do que se faz no celular pode faltar na TV. Aniversários, contagens, lembretes da
 * casa, serviços, moedas e os lembretes do Cuidar de longe só se editavam no painel; desde 21/12/2026 a TV faz o mesmo.
 */
class HouseListsOnTvTest {
    private val listas = CodeSource.file("ConfigOnTvLists.kt").readText()

    @Test fun aTvFazTudoQueOPainelFaz() {
        for (op in listOf("Aniversarios.adicionar", "Aniversarios.remover", "HomeCards.adicionarContagem", "HomeCards.removerContagem",
            "HomeCards.adicionarLembrete", "HomeCards.removerLembrete", "HomeCards.adicionarServico", "HomeCards.removerServico",
            "HomeCardsTv.definirMoedas")) assertTrue("falta $op na TV", "$op(" in listas)
        assertTrue("a porta fica nas Configurações", "listasDaCasaNaTv()" in CodeSource.file("ConfigPowerTab.kt").readText())
    }

    @Test fun cuidarDeLongeEscreveLembreteNaTv() {
        assertTrue("CuidarDeLonge.salvarLembrete(" in CodeSource.file("CuidarDeLongeActivity.kt").readText())
    }

    @Test fun celularSegueComoAtalho() {
        for (d in listOf("ANIVERSARIOS", "CARTOES_HOME")) assertTrue("sem QR de $d", "DestinoPainel.$d" in listas)
    }

    @Test fun minutosDeCincoEmCincoSemPerderOGravadoPeloCelular() {
        assertEquals((0..55 step 5).toList(), PickersOnTv.minutos(null))
        assertEquals((0..55 step 5).toList(), PickersOnTv.minutos(30))
        assertEquals(listOf(5, 7, 10), PickersOnTv.minutos(7).subList(1, 4))
    }

    @Test fun diasDoMes() {
        assertEquals("29/02 vale para aniversário", 29, PickersOnTv.diasDoMes(2, null))
        assertEquals(28, PickersOnTv.diasDoMes(2, 2027))
        assertEquals(29, PickersOnTv.diasDoMes(2, 2028))
        assertEquals(30, PickersOnTv.diasDoMes(4, 2027))
    }

    /** Os bits daqui começam no domingo; os da pílula (HomeCards), na segunda. A ida e volta não pode trocar o dia. */
    @Test fun diasDaSemana() {
        assertEquals("segunda a sexta na pílula", 0b0011111, CuidarDeLonge.diasParaSegunda(PickersOnTv.UTEIS))
        assertEquals("sábado e domingo na pílula", 0b1100000, CuidarDeLonge.diasParaSegunda(PickersOnTv.FIM_DE_SEMANA))
        for (i in 0..6) {
            val so = PickersOnTv.alternarDia(0, i)
            assertEquals(so, CuidarDeLonge.diasDeSegunda(CuidarDeLonge.diasParaSegunda(so)))
            assertEquals(0, PickersOnTv.alternarDia(so, i))
        }
    }
}
