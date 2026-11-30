package br.paulo.tvlauncher.listen

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #714 (30/11/2026): peças da CruzOuvir desligadas pelo adb para medir uma por vez na Sala. */
class ListenDebugTest {
    @Test fun soNomesConhecidos() {
        assertEquals(setOf("sombra", "veu"), ListenDebug.ler(" Sombra, veu ,xyz,,"))
        assertEquals(emptySet<String>(), ListenDebug.ler(null))
        assertEquals(emptySet<String>(), ListenDebug.ler(""))
    }

    @Test fun ligadoNaTelaENoComando() {
        assertTrue("CruzOuvir lê a lista ao montar", "ListenDebug.desligadas(ctx)" in CodeSource.file("CruzOuvir.kt").readText())
        assertTrue("comando do adb", "\"ouvir_pecas\" -> br.paulo.tvlauncher.listen.ListenDebug.comando(" in CodeSource.file("ComandosExtras.kt").readText())
    }
}
