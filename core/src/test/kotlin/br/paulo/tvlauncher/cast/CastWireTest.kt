package br.paulo.tvlauncher.cast

import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CastWireTest {
    private val m = CastMessage("sender-0", "receiver-0", CastProtocol.NS_CONNECTION, """{"type":"CONNECT"}""")

    @Test fun bytesConhecidosDoProtobuf() {
        // Escrito à mão a partir de cast_channel.proto: 08 00 | 12 08 "sender-0" | 1a 0a "receiver-0" | 22 .. ns | 28 00 | 32 .. json
        val b = CastWire.encode(CastMessage("a", "b", "n", "p"))
        assertArrayEquals(byteArrayOf(0x08, 0, 0x12, 1, 'a'.code.toByte(), 0x1a, 1, 'b'.code.toByte(),
            0x22, 1, 'n'.code.toByte(), 0x28, 0, 0x32, 1, 'p'.code.toByte()), b)
    }

    @Test fun idaEVolta() {
        assertEquals(m, CastWire.decode(CastWire.encode(m)))
    }

    @Test fun quadroTemPrefixoDeTamanho() {
        val f = CastWire.frame(m)
        val n = ((f[0].toInt() and 0xFF) shl 24) or ((f[1].toInt() and 0xFF) shl 16) or ((f[2].toInt() and 0xFF) shl 8) or (f[3].toInt() and 0xFF)
        assertEquals(f.size - 4, n)
        assertEquals(m, CastWire.readFrame(ByteArrayInputStream(f)))
    }

    @Test fun doisQuadrosSeguidosEFimLimpo() {
        val s = ByteArrayInputStream(CastWire.frame(m) + CastWire.frame(m.copy(destination = "x")))
        assertEquals("receiver-0", CastWire.readFrame(s)!!.destination)
        assertEquals("x", CastWire.readFrame(s)!!.destination)
        assertNull(CastWire.readFrame(s))
    }

    @Test fun textoComAcentoEPayloadLongo() {
        val big = CastMessage("s", "d", "n", "ação ${"é".repeat(500)}") // > 127 bytes: varint de 2 bytes
        assertEquals(big, CastWire.decode(CastWire.encode(big)))
    }

    @Test fun tamanhoAbsurdoNaoAloca() {
        val ruim = byteArrayOf(0x7F, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 1)
        assertThrows(IllegalArgumentException::class.java) { CastWire.readFrame(ByteArrayInputStream(ruim)) }
    }

    @Test fun cortadoNoMeioDaErro() {
        val f = CastWire.frame(m)
        assertThrows(IllegalArgumentException::class.java) { CastWire.readFrame(ByteArrayInputStream(f.copyOf(f.size - 3))) }
    }

    @Test fun camposDesconhecidosVarintSaoIgnorados() {
        val com = CastWire.encode(m) + byteArrayOf(0x38, 0x05) // campo 7 varint, ignorado
        assertEquals(m, CastWire.decode(com))
    }
}
