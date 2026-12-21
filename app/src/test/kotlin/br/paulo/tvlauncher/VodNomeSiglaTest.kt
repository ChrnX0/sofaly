package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Vod
import org.junit.Assert.assertEquals
import org.junit.Test

/** O prefixo de país da lista ("BR: ") sai do nome, mas título que começa com sigla de verdade fica inteiro. */
class VodNomeSiglaTest {
    @Test fun tituloComSiglaNaoPerdeAPrimeiraPalavra() {
        for (t in listOf("CSI: Miami", "FBI: Most Wanted", "IT: Chapter Two", "UFC - Fight Night", "SAW: X", "CSI - Vegas"))
            assertEquals(t, Vod.nomeLimpo(t))
    }

    @Test fun prefixoDeListaContinuaSaindo() {
        assertEquals("Filme", Vod.nomeLimpo("BR: Filme"))
        assertEquals("Filme", Vod.nomeLimpo("PT - Filme"))
        assertEquals("Filme", Vod.nomeLimpo("|PT| Filme"))
        assertEquals("X", Vod.nomeLimpo("[EN] - X"))
        assertEquals("Filme", Vod.nomeLimpo("(US) - Filme"))
        assertEquals("Filme", Vod.nomeLimpo("XX | Filme"))
        assertEquals("CSI: Miami", Vod.nomeLimpo("BR: CSI: Miami"))
    }
}
