package br.paulo.tvlauncher.parts

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A lista das partes mora em 4 lugares (refatoração G, 02/12/2026): PartsPlan.KNOWN (o que o Atualizador aceita),
 * Parts.ALL (o que o app instala sob demanda), as pastas de features/ (o que o Gradle monta) e PARTES em
 * scripts/parts-publish.py (o que o Release publica). Uma parte nova esquecida num deles mandaria TVs ao APK cheio ou,
 * pior, faria o índice pular uma parte de que a base precisa. Este teste prende os quatro juntos.
 */
class PartsConsistencyTest {
    private val repo = CodeSource.repo

    private fun pastasFeatures(): Set<String> =
        File(repo, "features").listFiles().orEmpty().filter { it.isDirectory }.map { it.name }.toSet()

    private fun partesDoScript(): Set<String> {
        val linha = File(repo, "scripts/parts-publish.py").readLines().first { it.startsWith("PARTES = [") }
        return Regex("\"([a-z0-9_]+)\"").findAll(linha.substringBefore("]")).map { it.groupValues[1] }.toSet()
    }

    @Test fun theFourListsMatch() {
        val known = PartsPlan.KNOWN
        assertEquals(setOf(PartsPlan.BASE) + Parts.ALL, known)
        assertEquals(setOf(PartsPlan.BASE) + pastasFeatures(), known)
        assertEquals(known, partesDoScript())
    }

    /** Toda parte é sob demanda de verdade: o app abre sem ela (o parts-publish.py marca "onDemand" lendo isto). */
    @Test fun everyFeatureIsOnDemand() {
        for (p in pastasFeatures()) {
            val manifesto = File(repo, "features/$p/src/main/AndroidManifest.xml").readText()
            assertTrue("features/$p não é <dist:on-demand/>", manifesto.contains("<dist:on-demand"))
        }
    }
}
