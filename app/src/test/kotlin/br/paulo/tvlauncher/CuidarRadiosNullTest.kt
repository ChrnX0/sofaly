package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.listen.Radios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CuidarRadiosNullTest {
    @Test fun cuidarDeLongeDeJsonIgnoraCamposNull() {
        val c = CuidarDeLonge.deJson("""
            {"nome":null,"aparelhos":[null,"dev1"],"avisos":[null,"AJUDA"],"tecla":null,
             "consentimento":null,"lembretes":[{"id":1,"hora":8,"minuto":0,"texto":null}]}
        """.trimIndent())
        assertEquals("", c.nome)
        assertEquals(listOf("dev1"), c.aparelhos)
        assertEquals("", c.consentimento)
        assertTrue(c.lembretes.isEmpty())

        val e = CuidarDeLonge.estadoDeJson("""{"marcas":[{"c":null,"m":10}]}""")
        assertTrue(e.marcas.isEmpty())
    }

    @Test fun radiosDeJsonIgnoraCamposNull() {
        val l = Radios.deJson("""
            [{"id":null,"nome":null,"url":"https://radio.example/stream"},
             {"id":null,"nome":"MPB FM","url":"https://radio.example/mpb","pais":null,"tags":null,"codec":null,"logo":null}]
        """.trimIndent())
        assertEquals(1, l.size)
        assertEquals("MPB FM", l[0].nome)
        assertTrue(l[0].id.startsWith("url:"))
        assertEquals("", l[0].pais)
        assertEquals("", l[0].tags)
        assertEquals("", l[0].codec)
        assertEquals("", l[0].logo)
    }
}
