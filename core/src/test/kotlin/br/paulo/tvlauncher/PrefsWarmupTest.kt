package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

/** Quais preferências o PrefsWarmup lê depois do 1º quadro da HOME, e em que ordem (09/12/2026). */
class PrefsWarmupTest {
    @Test fun menoresPrimeiroSemVaziosGrandesNemBackup() {
        val d = Files.createTempDirectory("prefs").toFile()
        d.resolve("grande.xml").writeBytes(ByteArray(300 * 1024))
        d.resolve("medio.xml").writeText("x".repeat(500))
        d.resolve("pequeno.xml").writeText("x")
        d.resolve("vazio.xml").writeText("")
        d.resolve("pequeno.bak").writeText("x")
        d.resolve("pasta.xml").mkdir()
        assertEquals(listOf("pequeno", "medio"), PrefsWarmup.nomes(d))
        assertEquals(emptyList<String>(), PrefsWarmup.nomes(null))
        d.deleteRecursively()
    }
}
