package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** O que o Continuar da cruz leu mora em HomeCrossContinue (refatoração G, 07/12/2026): a MainActivity não volta a declarar solto. */
class HomeCrossContinueTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val dados get() = CodeSource.file("HomeCrossContinue.kt").readText()
    private val antigos = listOf("cruzTemTv", "cruzTemVod", "cruzInfantil", "cruzContinuarLido", "ultimoTv", "ultimoTvEm",
        "radioCruz", "podcastCruz", "midiaCruz", "midiaPorApp", "assinadosCruz")

    @Test fun aMainActivityNaoDeclaraOContinuarDaCruz() {
        val soltos = antigos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("Continuar da cruz na MainActivity (vai em HomeCrossContinue): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val continuarCruz = br.paulo.tvlauncher.home.HomeCrossContinue()"))
    }

    /** O que a fila dos apps grava fora da tela continua @Volatile (como era na MainActivity). */
    @Test fun lidosForaDaTelaContinuamVolateis() {
        for (c in listOf("infantil", "radio", "podcast", "midia", "midiaPorApp", "assinados"))
            assertTrue("$c @Volatile", Regex("""@Volatile var $c\b""").containsMatchIn(dados))
        for (c in listOf("temTv", "temVod", "lido", "ultimoTv", "ultimoTvEm"))
            assertTrue("$c em HomeCrossContinue", Regex("""\bvar $c\b""").containsMatchIn(dados))
    }
}
