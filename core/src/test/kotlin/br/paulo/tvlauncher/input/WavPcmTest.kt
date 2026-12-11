package br.paulo.tvlauncher.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

/** O cabeçalho que o motor de voz grava vira AudioTrack; o resto volta para o MediaPlayer (null). */
class WavPcmTest {
    private fun le16(o: ByteArrayOutputStream, v: Int) { o.write(v and 0xff); o.write((v shr 8) and 0xff) }
    private fun le32(o: ByteArrayOutputStream, v: Int) { le16(o, v and 0xffff); le16(o, (v ushr 16) and 0xffff) }

    private fun wav(
        rate: Int = 24000, channels: Int = 1, bits: Int = 16, format: Int = 1,
        dados: Int = 100, tamanhoDeclarado: Int = dados, extra: ByteArray? = null,
    ): ByteArray {
        val o = ByteArrayOutputStream()
        o.write("RIFF".toByteArray()); le32(o, 0); o.write("WAVE".toByteArray())
        o.write("fmt ".toByteArray()); le32(o, 16)
        le16(o, format); le16(o, channels); le32(o, rate); le32(o, rate * channels * bits / 8)
        le16(o, channels * bits / 8); le16(o, bits)
        if (extra != null) { o.write("LIST".toByteArray()); le32(o, extra.size); o.write(extra); if (extra.size % 2 == 1) o.write(0) }
        o.write("data".toByteArray()); le32(o, tamanhoDeclarado)
        o.write(ByteArray(dados))
        return o.toByteArray()
    }

    @Test fun wavDoMotorDeVoz() {
        val b = wav()
        assertEquals(WavPcm.Info(24000, 1, 44, 100), WavPcm.read(b))
    }

    @Test fun blocoExtraImparAntesDosDados() {
        val i = WavPcm.read(wav(extra = ByteArray(3)))!!
        assertEquals(44 + 8 + 4, i.dataOffset)
        assertEquals(100, i.dataLength)
    }

    @Test fun tamanhoZeroOuGrandeDemaisValeOQueExiste() {
        assertEquals(100, WavPcm.read(wav(tamanhoDeclarado = 0))!!.dataLength)
        assertEquals(100, WavPcm.read(wav(tamanhoDeclarado = -1))!!.dataLength)
        assertEquals(100, WavPcm.read(wav(tamanhoDeclarado = 5000))!!.dataLength)
    }

    @Test fun cortaNoQuadroInteiro() {
        assertEquals(100, WavPcm.read(wav(channels = 2, dados = 102))!!.dataLength)
        assertEquals(98, WavPcm.read(wav(channels = 1, dados = 99))!!.dataLength)
    }

    @Test fun foraDoFormatoVoltaParaOMediaPlayer() {
        assertNull(WavPcm.read(wav(bits = 8)))
        assertNull(WavPcm.read(wav(format = 3)))
        assertNull(WavPcm.read(wav(channels = 6)))
        assertNull(WavPcm.read(wav(rate = 96000)))
        assertNull(WavPcm.read(wav(dados = 0)))
        assertNull(WavPcm.read("OggS0000000000000000".toByteArray()))
        assertNull(WavPcm.read(ByteArray(0)))
        assertNull(WavPcm.read(wav().copyOf(30)))
    }
}
