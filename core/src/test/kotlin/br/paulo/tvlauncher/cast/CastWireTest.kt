package br.paulo.tvlauncher.cast

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.SocketTimeoutException
import org.junit.Assert.assertTrue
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

    @Test fun mensagemBinariaIdaEVolta() {
        val b = CastMessage("sender-0", "receiver-0", CastProtocol.NS_DEVICEAUTH, "", byteArrayOf(0, 1, 2, -1, 127))
        val back = CastWire.decode(CastWire.encode(b))
        assertArrayEquals(b.binary, back.binary); assertEquals(b, back)
        assertTrue(CastWire.decode(CastWire.encode(m)).binary == null)
    }

    /** Entrega os bytes em levas e lança timeout entre elas, como um soquete com soTimeout curto numa rede com soluço. */
    private class Soluco(private val levas: List<ByteArray>) : InputStream() {
        private var i = 0; private var off = 0; private var timeoutPendente = false
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, o: Int, n: Int): Int {
            if (timeoutPendente) { timeoutPendente = false; throw SocketTimeoutException("Read timed out") }
            if (i >= levas.size) return -1
            val leva = levas[i]; val k = minOf(n, leva.size - off)
            System.arraycopy(leva, off, b, o, k); off += k
            if (off == leva.size) { i++; off = 0; timeoutPendente = i < levas.size }
            return k
        }
    }

    // cast-3
    @Test fun timeoutNoMeioDoCabecalhoOuDoCorpoNaoPerdeBytes() {
        val f = CastWire.frame(m) + CastWire.frame(CastMessage("a", "b", "c", "segunda"))
        for (corte in listOf(1, 2, 3, 4, 5, 10, f.size / 2 - 1)) {
            val r = CastWire.FrameReader(Soluco(listOf(f.copyOfRange(0, corte), f.copyOfRange(corte, f.size))))
            var primeira: CastMessage? = null; var timeouts = 0
            while (primeira == null) { try { primeira = r.read() } catch (e: SocketTimeoutException) { timeouts++ } }
            assertEquals("corte em $corte", m, primeira); assertEquals(1, timeouts)
            var segunda: CastMessage? = null
            while (segunda == null) { try { segunda = r.read() } catch (e: SocketTimeoutException) { } }
            assertEquals("segunda", segunda.payload)
        }
    }

    @Test fun bytesLidosCrescemMesmoComQuadroIncompleto() {
        val f = CastWire.frame(m)
        val r = CastWire.FrameReader(Soluco(listOf(f.copyOfRange(0, 6), f.copyOfRange(6, f.size))))
        try { r.read() } catch (e: SocketTimeoutException) { }
        assertEquals(6L, r.bytesRead)
    }

    @Test fun fimDoFluxoNoMeioDoQuadroDaErro() {
        val f = CastWire.frame(m)
        assertThrows(IllegalArgumentException::class.java) { CastWire.FrameReader(ByteArrayInputStream(f.copyOf(2))).read() }
    }
}
