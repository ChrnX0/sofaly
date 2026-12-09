package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** O ícone do clima só vai à GPU depois do 1º quadro da HOME (trace da Sala, 09/12/2026: ~34 ms dentro do quadro). */
class HomeWeatherFirstFrameTest {
    private val clima get() = CodeSource.file("HomeWeather.kt").readText()

    @Test fun iconeEsperaOPrimeiroQuadro() {
        val c = clima
        assertTrue(c.contains("AfterFirstFrame.run(LauncherApp.ADIAR_MS) { if (!isDestroyed) mostrarIconeJa(icone) }"))
        // Só um caminho troca o bitmap: o mostrarIconeJa, chamado apenas pelo mostrarIcone.
        assertEquals(1, Regex("""mostrarIconeJa\(icone\)""").findAll(c).count())
        assertTrue(c.substringAfter("private fun MainActivity.mostrarIconeJa(").contains("imgIcone.setImageBitmap("))
        assertEquals(1, Regex("""imgIcone\.setImageBitmap\(""").findAll(c).count())
    }
}
