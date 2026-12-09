package br.paulo.tvlauncher

import br.paulo.tvlauncher.listen.Radios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A ordem dos espelhos do radio-browser depois de um pedido: o que respondeu na frente, o que falhou no fim. */
class RadiosEspelhosTest {
    @Test
    fun espelhoQueRespondeuVaiParaAFrenteEOsQueFalharamParaOFim() {
        assertEquals(listOf("c", "d", "a", "b"), Radios.ordemDepois(listOf("a", "b", "c", "d"), "c", listOf("a", "b")))
    }

    @Test
    fun semFalhaAOrdemNaoMuda() {
        assertEquals(listOf("a", "b", "c"), Radios.ordemDepois(listOf("a", "b", "c"), "a", emptyList()))
    }

    @Test
    fun naoRepeteNemPerdeEspelho() {
        val r = Radios.ordemDepois(listOf("a", "b", "c"), "b", listOf("a"))
        assertEquals(listOf("b", "c", "a"), r)
        assertEquals(3, r.size)
    }

    @Test
    fun corpoVazioOuHtmlNaoContaComoRespostaDoEspelho() {
        assertFalse(Radios.pareceJson(""))
        assertFalse(Radios.pareceJson("  \n"))
        assertFalse(Radios.pareceJson("<html><body>502 Bad Gateway</body></html>"))
    }

    @Test
    fun listaEObjetoJsonContamComoResposta() {
        assertTrue(Radios.pareceJson("[]"))
        assertTrue(Radios.pareceJson("\n [{\"name\":\"x\"}]"))
        assertTrue(Radios.pareceJson("{\"ok\":true}"))
    }
}
