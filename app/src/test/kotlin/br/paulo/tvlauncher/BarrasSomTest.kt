package br.paulo.tvlauncher

import br.paulo.tvlauncher.listen.BarrasSom
import org.junit.Assert.assertEquals
import org.junit.Test

/** As barrinhas de som da home pedem quadro na mesma grade de 66 ms (30/11/2026): duas barrinhas = um quadro só. */
class BarrasSomTest {
    @Test fun duasBarrinhasCaemNaMesmaMarca() {
        for (a in 1000L..1200L) for (b in listOf(a + 7, a + 30, a + 65)) {
            val marcaA = a + BarrasSom.proximoQuadroEm(a)
            val marcaB = b + BarrasSom.proximoQuadroEm(b)
            assertEquals(0L, marcaA % BarrasSom.QUADRO_MS)
            assertEquals(0L, marcaB % BarrasSom.QUADRO_MS)
            assert(BarrasSom.proximoQuadroEm(a) in 1..BarrasSom.QUADRO_MS)
        }
    }
}
