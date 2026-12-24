package br.paulo.tvlauncher.telas

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URL

/** A rede de mentira fica instalada no processo até o fim: os testes que rodam depois precisam do URL de sempre. */
class RedeDeTesteTest {
    @Test fun aPortaPadraoContinuaAMesmaDepoisDeDesligar() {
        RedeDeTeste.ligar { null }
        RedeDeTeste.desligar()
        assertEquals(443, URL("https://exemplo.test/a").defaultPort)
        assertEquals(80, URL("http://exemplo.test/a").defaultPort)
    }
}
