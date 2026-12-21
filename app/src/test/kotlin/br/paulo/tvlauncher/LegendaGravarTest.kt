package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.LegendaBaixar
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test

class LegendaGravarTest {
    private fun pasta() = java.nio.file.Files.createTempDirectory("leg").toFile()

    @Test fun gravaOriginalEDestino() {
        val d = pasta()
        val orig = File(d, "v.orig.srt"); val dest = File(d, "v.srt")
        assertEquals(dest, LegendaBaixar.gravarPar(orig, dest, "um", original = true))
        assertEquals("um", orig.readText()); assertEquals("um", dest.readText())
    }

    @Test fun ajusteNaoMexeNaOriginal() {
        val d = pasta()
        val orig = File(d, "v.orig.srt").apply { writeText("original") }; val dest = File(d, "v.srt")
        LegendaBaixar.gravarPar(orig, dest, "atrasada", original = false)
        assertEquals("original", orig.readText()); assertEquals("atrasada", dest.readText())
    }

    @Test fun destinoQueNaoGravaLancaEEmVezDeFingirQueGravou() {
        val d = pasta()
        val orig = File(d, "v.orig.srt")
        val dest = File(d, "v.srt").apply { mkdirs(); File(this, "x").writeText("x") }   // pasta cheia: o rename falha
        try { LegendaBaixar.gravarPar(orig, dest, "nova", original = true); fail("devia lançar") } catch (_: IllegalStateException) {}
        assertFalse(dest.isFile)
    }
}
