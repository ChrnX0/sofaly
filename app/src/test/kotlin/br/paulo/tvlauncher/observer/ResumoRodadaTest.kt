package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #714 (30/11/2026): o SLOW_HOME leva como foi a rodada e o que esteve na tela, para achar o uso real que fica lento. */
class ResumoRodadaTest {
    @Test fun resumoCurto() {
        assertEquals("600 q em 41 s; lentos 160; >2x 30; pior 210 ms", Desempenho.resumoRodada(600, 160, 30, 210.7, 40_600))
        assertEquals("600 q em 0 s; lentos 0; >2x 0; pior 0 ms", Desempenho.resumoRodada(600, 0, 0, 0.0, -5))
    }

    @Test fun contextoDoSlowHomeLevaRodadaETrilha() {
        val obs = CodeSource.file("ObserverTv.kt").readText()
        assertTrue(".put(\"round\", DesempenhoTv.ultimaRodada)" in obs)
        assertTrue(".put(\"trail\", ScreenTrail.texto())" in obs)
        assertTrue("o mundo vai para a trilha", "ScreenTrail.marcar(\"mundo_\" + c.cat.id, \"Home\")" in CodeSource.file("StripLayer.kt").readText())
    }
}
