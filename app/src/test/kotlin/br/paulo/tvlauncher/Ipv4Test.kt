package br.paulo.tvlauncher

import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.network.Ipv4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import br.paulo.tvlauncher.network.Presenca

/** Um IPv4 lido de um jeito só em todas as telas (30/11/2026): o que vale nos Jogos vale na Presença. */
class Ipv4Test {
    @Test fun estrito() {
        assertEquals(listOf(192, 168, 1, 10), Ipv4.parse("192.168.1.10")!!.toList())
        listOf("010.0.0.1", "1.2.3", "1.2.3.4.5", "256.1.1.1", "-0.1.1.1", "+1.1.1.1", "1..1.1", "a.b.c.d", "1.2.3.1234", " 1.2.3.4")
            .forEach { assertNull(it, Ipv4.parse(it)) }
        assertTrue(Ipv4.valid("0.0.0.0"))
    }

    @Test fun casa() {
        assertTrue(Ipv4.isPrivate(Ipv4.parse("10.0.0.1")!!))
        assertTrue(Ipv4.isPrivate(Ipv4.parse("172.31.255.1")!!))
        assertFalse(Ipv4.isPrivate(Ipv4.parse("172.32.0.1")!!))
        assertTrue(Ipv4.isPrivate(Ipv4.parse("192.168.0.5")!!))
        assertFalse(Ipv4.isPrivate(Ipv4.parse("8.8.8.8")!!))
    }

    @Test fun mesmaRegraNasTelas() {
        assertFalse("Jogos recusa zero à esquerda, como a Presença", Jogos.ipValido("010.0.0.1"))
        assertEquals(listOf("192.168.1.2"), Presenca.lerIps("010.0.0.1, 192.168.1.2, 8.8.8.8"))
    }

    /** Revisão, 01/12/2026: o que já estava guardado com zero à esquerda é lido (decimal) e volta sem os zeros. */
    @Test fun formaUnicaAceitaZerosAntigos() {
        assertEquals("192.168.1.5", Ipv4.canonical("192.168.001.005"))
        assertEquals("10.0.0.10", Ipv4.canonical(" 010.000.000.010 "))   // decimal, nunca octal
        assertEquals("192.168.1.10", Ipv4.canonical("192.168.1.10"))
        assertNull(Ipv4.canonical("192.168.1.256"))
        assertNull(Ipv4.canonical("192.168.1"))
        assertNull(Ipv4.canonical("192.168.0001.1"))
        assertNull(Ipv4.canonical("casa.local"))
        assertNull(Ipv4.canonical(""))
        assertTrue(Ipv4.valid(Ipv4.canonical("192.168.001.005")!!))
    }

    @Test fun homeAssistantGuardadoComZerosSegueDeCasa() {
        assertEquals("http://192.168.1.5:8123", br.paulo.tvlauncher.network.CasaHA.enderecoValido("http://192.168.001.005:8123/"))
        assertTrue(br.paulo.tvlauncher.network.CasaHA.hostDeCasa("192.168.001.005"))
        assertNull(br.paulo.tvlauncher.network.CasaHA.enderecoValido("http://008.008.008.008"))   // público segue fora
    }
}
