package br.paulo.tvlauncher.image

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** O disco das imagens (era o do PlayerLogos): baixa uma vez, lê do disco depois, poda pelo uso mais antigo. */
class ImageDiskTest {
    @get:Rule val pasta = TemporaryFolder()

    @Test fun baixaUmaVezEDepoisLeDoDisco() {
        val dir = pasta.newFolder("logos")
        var baixou = 0
        val primeira = ImageDisk.read(dir, "https://x.invalid/a.png", 1_000_000) { baixou++; byteArrayOf(1, 2, 3) }!!
        assertFalse(primeira.fromDisk)
        assertTrue(primeira.file.exists())
        val segunda = ImageDisk.read(dir, "https://x.invalid/a.png", 1_000_000) { baixou++; byteArrayOf(9) }!!
        assertTrue(segunda.fromDisk)
        assertArrayEquals(byteArrayOf(1, 2, 3), segunda.bytes)
        assertEquals(1, baixou)
        assertEquals(0, dir.listFiles()!!.count { it.name.endsWith(".tmp") })   // nenhum temporário largado
    }

    @Test fun naoVeioNaoGrava() {
        val dir = pasta.newFolder("logos")
        assertNull(ImageDisk.read(dir, "https://x.invalid/b.png", 1_000_000) { null })
        assertEquals(0, dir.listFiles()!!.size)
    }

    @Test fun enderecosDiferentesArquivosDiferentes() {
        val dir = pasta.newFolder("logos")
        val a = ImageDisk.file(dir, "https://x.invalid/a.png")
        val b = ImageDisk.file(dir, "https://x.invalid/b.png")
        assertFalse(a == b)
        assertEquals(40, a.name.length)   // SHA-1 em hexadecimal, o mesmo nome de antes (o cache das TVs continua valendo)
    }

    @Test fun podaApagaOUsoMaisAntigoAteCaber() {
        val dir = pasta.newFolder("logos")
        val velho = dir.resolve("velho").apply { writeBytes(ByteArray(60)); setLastModified(1_000_000) }
        val novo = dir.resolve("novo").apply { writeBytes(ByteArray(60)); setLastModified(2_000_000) }
        val tmp = dir.resolve("x.tmp").apply { writeBytes(ByteArray(500)) }
        ImageDisk.prune(dir, 100)
        assertFalse(velho.exists()); assertTrue(novo.exists())
        assertTrue("temporário em escrita não entra na poda", tmp.exists())
    }
}
