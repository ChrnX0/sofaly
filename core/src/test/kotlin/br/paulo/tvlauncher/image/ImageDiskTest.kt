package br.paulo.tvlauncher.image

import br.paulo.tvlauncher.DiskWriteQueue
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

    /** Grava na hora, na mesma thread. */
    private fun naHora() = DiskWriteQueue(1_000_000, quietMs = 0) { it() }

    @Test fun baixaUmaVezEDepoisLeDoDisco() {
        val dir = pasta.newFolder("logos")
        var baixou = 0
        val primeira = ImageDisk.read(dir, "https://x.invalid/a.png", 1_000_000, naHora()) { baixou++; byteArrayOf(1, 2, 3) }!!
        assertFalse(primeira.fromDisk)
        assertTrue(primeira.file.exists())
        val segunda = ImageDisk.read(dir, "https://x.invalid/a.png", 1_000_000, naHora()) { baixou++; byteArrayOf(9) }!!
        assertTrue(segunda.fromDisk)
        assertArrayEquals(byteArrayOf(1, 2, 3), segunda.bytes)
        assertEquals(1, baixou)
        assertEquals(0, dir.listFiles()!!.count { it.name.endsWith(".tmp") })   // nenhum temporário largado
    }

    @Test fun naoVeioNaoGrava() {
        val dir = pasta.newFolder("logos")
        assertNull(ImageDisk.read(dir, "https://x.invalid/b.png", 1_000_000, naHora()) { null })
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

    /** O defeito da Sala (22/12/2026): com o pen drive parado, a capa que chegou da rede e a que já estava no disco aparecem. */
    @Test fun discoParadoNaGravacaoNaoSeguraACapa() {
        val dir = pasta.newFolder("logos")
        ImageDisk.file(dir, "https://x.invalid/velha.png").writeBytes(byteArrayOf(7))
        val solta = java.util.concurrent.CountDownLatch(1)
        val parado = java.util.concurrent.CountDownLatch(1)
        val fila = DiskWriteQueue(1_000_000, quietMs = 0) { t -> Thread(t).apply { isDaemon = true }.start() }
        fila.put(dir.resolve("travada"), ByteArray(1)) { _, _ -> parado.countDown(); solta.await() }   // o disco para aqui
        assertTrue(parado.await(5, java.util.concurrent.TimeUnit.SECONDS))
        val leitor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            var baixou = 0
            fun ler(u: String) = leitor.submit<ImageDisk.Read?> { ImageDisk.read(dir, u, 1_000_000, fila) { baixou++; byteArrayOf(1, 2) } }
                .get(5, java.util.concurrent.TimeUnit.SECONDS)!!
            assertArrayEquals(byteArrayOf(1, 2), ler("https://x.invalid/nova.png").bytes)
            assertArrayEquals(byteArrayOf(7), ler("https://x.invalid/velha.png").bytes)
            // Pedida de novo antes de gravada: vem da memória, sem baixar outra vez.
            assertArrayEquals(byteArrayOf(1, 2), ler("https://x.invalid/nova.png").bytes)
            assertEquals(1, baixou)
        } finally { solta.countDown(); leitor.shutdownNow() }
    }

    @Test fun gravacaoQueFalhaNaoPerdeACapa() {
        val dir = pasta.newFile("nao-e-pasta")   // gravar aqui dentro sempre falha
        var baixou = 0
        repeat(2) { assertArrayEquals(byteArrayOf(5), ImageDisk.read(dir, "https://x.invalid/a.png", 1_000_000, naHora()) { baixou++; byteArrayOf(5) }!!.bytes) }
        assertEquals("sem cache, baixa de novo", 2, baixou)
    }

    @Test fun lerMarcaOUsoNoMaximoUmaVezPorDia() {
        val dir = pasta.newFolder("logos")
        val agora = System.currentTimeMillis()
        fun lida(idadeMs: Long): Long {
            val f = ImageDisk.file(dir, "https://x.invalid/a.png").apply { writeBytes(byteArrayOf(1)); setLastModified(agora - idadeMs) }
            ImageDisk.read(dir, "https://x.invalid/a.png", 1_000_000, naHora()) { null }
            return agora - f.lastModified()
        }
        assertTrue(lida(3_600_000) > 3_000_000)
        assertTrue(lida(48 * 3_600_000L) < 60_000)
    }
}
