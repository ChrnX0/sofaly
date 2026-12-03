package br.paulo.tvlauncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** O comando de medição da HOME (EXTRAS home_pecas): só peças conhecidas entram, e a lista vazia volta tudo. */
class HomeDrawDebugTest {
    @Test fun lePecasConhecidas() {
        assertEquals(setOf("sombra", "recorte"), HomeDrawDebug.ler(" Sombra, recorte ,nada,"))
        assertEquals(emptySet<String>(), HomeDrawDebug.ler(null))
        assertEquals(emptySet<String>(), HomeDrawDebug.ler(""))
    }

    @Test fun listaVaziaVoltaTudo() {
        var refez = 0
        HomeDrawDebug.aoMudar = { refez++ }
        try {
            assertTrue(HomeDrawDebug.comando("fundo,sombra_texto").startsWith("desligadas=fundo,sombra_texto"))
            assertEquals(setOf("fundo", "sombra_texto"), HomeDrawDebug.desligadas)
            assertTrue(HomeDrawDebug.comando("").startsWith("desligadas=nenhuma"))
            assertEquals(emptySet<String>(), HomeDrawDebug.desligadas)
            assertEquals("a HOME se refaz a cada troca", 2, refez)
        } finally { HomeDrawDebug.aoMudar = null; HomeDrawDebug.comando(null) }
    }
}
