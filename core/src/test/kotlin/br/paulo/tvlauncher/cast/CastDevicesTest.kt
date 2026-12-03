package br.paulo.tvlauncher.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastDevicesTest {
    private val txt = mapOf("id" to "A1B2C3D4-E5F6-0718-293A-4B5C6D7E8F90", "fn" to "Quarto", "md" to "Chromecast", "ca" to "5", "st" to "0")

    @Test fun leAnuncioDoChromecast() {
        val d = CastDevices.parse("Chromecast-a1b2c3d4e5f60718293a4b5c6d7e8f90", "192.168.1.50", 8009, txt)!!
        assertEquals("a1b2c3d4e5f60718293a4b5c6d7e8f90", d.id)
        assertEquals("Quarto", d.name); assertEquals("Chromecast", d.model); assertEquals(8009, d.port); assertEquals(5, d.capabilities)
        assertTrue(d.hasVideoOut)
    }

    @Test fun semNomeAmigavelUsaONomeDoServico() {
        val d = CastDevices.parse("Sala", "10.0.0.2", 0, mapOf("id" to "abcdef0123456789"))!!
        assertEquals("Sala", d.name); assertEquals(CastDevices.DEFAULT_PORT, d.port); assertNull(d.model); assertNull(d.capabilities)
        assertTrue("sem ca, deixa tentar", d.hasVideoOut)
    }

    @Test fun idVemDoNomeDoServicoSeFaltarNoTxt() {
        assertEquals("a1b2c3d4e5f6", CastDevices.parse("Chromecast-A1B2C3D4E5F6", "10.0.0.2", 8009, emptyMap())!!.id)
    }

    @Test fun semIpv4OuSemIdNaoServe() {
        assertNull(CastDevices.parse("x", null, 8009, txt))
        assertNull(CastDevices.parse("x", "fe80::1", 8009, txt))
        assertNull(CastDevices.parse("x", "300.1.1.1", 8009, txt))
        assertNull(CastDevices.parse("Sala", "10.0.0.2", 8009, emptyMap()))       // sem id algum
        assertNull(CastDevices.parse("Sala-xyz", "10.0.0.2", 8009, emptyMap()))   // sufixo não é id
    }

    @Test fun somSemVideoNaoServePraFilmeMasServePraRadio() {
        val d = CastDevices.parse("Cozinha", "10.0.0.3", 8009, mapOf("id" to "00112233", "ca" to "4"))!!
        assertFalse(d.hasVideoOut)
    }

    @Test fun portaAbsurdaCaiNaPadrao() = assertEquals(8009, CastDevices.parse("S", "10.0.0.2", 70000, txt)!!.port)

    @Test fun mergeSemRepetirNovoVenceEOrdenaPorNome() {
        fun dev(id: String, name: String, host: String) = CastDevice(id, name, null, host, 8009, null)
        val known = listOf(dev("aaaaaaaa", "Sala", "10.0.0.5"), dev("bbbbbbbb", "quarto", "10.0.0.6"))
        val out = CastDevices.merge(known, listOf(dev("aaaaaaaa", "Sala", "10.0.0.9"), dev("cccccccc", "Cozinha", "10.0.0.7")))
        assertEquals(listOf("Cozinha", "quarto", "Sala"), out.map { it.name })   // sem diferenciar maiúscula
        assertEquals("10.0.0.9", out.first { it.id == "aaaaaaaa" }.host)         // mudou de IP: o novo vence
    }

    @Test fun naoListaANossaPropriaTv() {
        fun dev(id: String, host: String) = CastDevice(id, id, null, host, 8009, null)
        val out = CastDevices.merge(emptyList(), listOf(dev("aaaaaaaa", "192.168.1.10"), dev("bbbbbbbb", "192.168.1.11")), setOf("192.168.1.10"))
        assertEquals(listOf("bbbbbbbb"), out.map { it.id })
    }

    @Test fun removerPeloId() {
        val a = CastDevice("aaaaaaaa", "A", null, "1.1.1.1", 8009, null)
        assertEquals(emptyList<CastDevice>(), CastDevices.remove(listOf(a), "aaaaaaaa"))
        assertEquals(listOf(a), CastDevices.remove(listOf(a), "zzzzzzzz"))
    }
}
