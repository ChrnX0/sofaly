package br.paulo.tvlauncher

import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.network.Ipv4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
