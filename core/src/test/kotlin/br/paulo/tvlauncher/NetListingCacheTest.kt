package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

class NetListingCacheTest {
    private var agora = 1_000L
    private var listagens = 0
    private fun lista(vararg n: String): () -> List<String> = { listagens++; n.toList() }

    @Test fun mesmaPastaDentroDoPrazoListaUmaVez() {
        val c = NetListingCache<String>({ agora })
        repeat(500) { c.obter("net:pc/roms", lista("a.sfc", "b.sfc")) }   // 500 ROMs perguntadas uma a uma
        assertEquals(1, listagens)
    }

    @Test fun passouOPrazoListaDeNovo() {
        val c = NetListingCache<String>({ agora })
        c.obter("p", lista("a"))
        agora += NetListingCache.VALIDADE_MS
        assertEquals(listOf("b"), c.obter("p", lista("b")))
        assertEquals(2, listagens)
    }

    @Test fun esquecerDepoisDeGravar() {
        val c = NetListingCache<String>({ agora })
        c.obter("p", lista("a"))
        c.esquecer("p")
        assertEquals(listOf("a", "novo"), c.obter("p", lista("a", "novo")))
        assertEquals(2, listagens)
    }

    @Test fun falhaNaoFicaGuardada() {
        val c = NetListingCache<String>({ agora })
        runCatching { c.obter("p") { listagens++; throw java.io.IOException("PC desligado") } }
        assertEquals(listOf("a"), c.obter("p", lista("a")))
        assertEquals(2, listagens)
    }

    @Test fun limiteTiraAMaisAntiga() {
        val c = NetListingCache<String>({ agora }, max = 2)
        c.obter("1", lista("a")); c.obter("2", lista("b")); c.obter("3", lista("c"))
        c.obter("2", lista("b")); c.obter("3", lista("c"))
        assertEquals(3, listagens)
        c.obter("1", lista("a"))
        assertEquals(4, listagens)
    }

    @Test fun relogioVoltouNaoUsaGuardada() {
        val c = NetListingCache<String>({ agora })
        c.obter("p", lista("a"))
        agora -= 5
        c.obter("p", lista("a"))
        assertEquals(2, listagens)
    }

    @Test fun esquecerDuranteAListagemNaoGuardaAListaVelha() {
        val c = NetListingCache<String>({ agora })
        // A listagem começou; no meio dela o app criou "game.srm" (outra thread esqueceu a pasta).
        val velha = c.obter("p") { listagens++; c.esquecer("p"); listOf("a") }
        assertEquals(listOf("a"), velha)
        assertEquals(listOf("a", "game.srm"), c.obter("p", lista("a", "game.srm")))
        assertEquals(2, listagens)
    }

    @Test fun apagarPastaEsqueceElaESubpastas() {
        val c = NetListingCache<String>({ agora })
        c.obter("net:pc/saves", lista("velho.srm")); c.obter("net:pc/saves/sub", lista("x")); c.obter("net:pc/savesB", lista("y"))
        c.esquecerArvore("net:pc/saves")
        assertEquals(listOf<String>(), c.obter("net:pc/saves", lista()))   // recriada vazia
        c.obter("net:pc/saves/sub", lista("x"))
        c.obter("net:pc/savesB", lista("y"))   // vizinha com nome parecido continua guardada
        assertEquals(5, listagens)
    }

    @Test fun apagarPastaDuranteListagemDeSubpastaNaoGuardaAListaVelha() {
        val c = NetListingCache<String>({ agora })
        // Lendo "saves/sub" pela rede; no meio, outra thread apaga "saves" inteira.
        c.obter("net:pc/saves/sub") { listagens++; c.esquecerArvore("net:pc/saves"); listOf("velho.srm") }
        assertEquals(listOf<String>(), c.obter("net:pc/saves/sub", lista()))   // a lista velha não ficou guardada
        assertEquals(2, listagens)
    }
}
