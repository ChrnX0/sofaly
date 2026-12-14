package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A cena do esmaecer (véu, elementos escondidos, relógio ou ilha) saiu do HomeDimmer para HomeDimScene.kt (14/12/2026).
 * Guarda a divisão: a cena mora no arquivo dela, e o HomeDimmer só decide quando escurecer e acordar.
 */
class HomeDimSceneTest {
    private val dimmer = CodeSource.file("HomeDimmer.kt").readText()
    private val cena = CodeSource.file("HomeDimScene.kt").readText()

    @Test fun aCenaMoraNoArquivoDela() {
        for (f in listOf("fun entrar(): Boolean", "fun acordar(animar: Boolean)", "fun escurecer(", "private fun registrar(",
            "FADE_MS", "VOLTA_MS", "escondidos", "sumidos"))
            assertTrue("HomeDimScene sem $f", f in cena)
        for (f in listOf("fun entrar(", "private fun registrar(", "escondidos", "sumidos", "setBackgroundColor"))
            assertFalse("HomeDimmer ainda tem $f", f in dimmer)
    }

    @Test fun oDimmerDelegaParaACena() {
        assertTrue("HomeDimScene(a, fundo, relogio, ilha)" in dimmer)
        assertTrue("cena.entrar()" in dimmer)
        assertTrue("cena.escurecer(alvo, p, inicio, rampa)" in dimmer)
        assertTrue("cena.acordar(animar)" in dimmer)
        assertTrue("val ativo get() = cena.ativo" in dimmer)
    }
}
