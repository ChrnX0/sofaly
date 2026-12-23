package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #714 (30/11/2026): o SLOW_HOME leva como foi a rodada e o que esteve na tela, para achar o uso real que fica lento. */
class ResumoRodadaTest {
    @Test fun resumoCurto() {
        assertEquals("600 q em 41 s; lentos 160; >2x 30; pior 210 ms", Desempenho.resumoRodada(600, 160, 30, 210.7, 40_600))
        assertEquals("600 q em 0 s; lentos 0; >2x 0; pior 0 ms", Desempenho.resumoRodada(600, 0, 0, 0.0, -5))
    }

    @Test fun arranqueDoProcessoNaoViraSinal() {
        // Os casos da Sala (30/11): rodadas começadas com o processo de 1-2 min são aquecimento; de 3 min em diante contam.
        val inicio = 1_000_000L
        assertTrue(Desempenho.aquecendo(inicio + 60_000, inicio))
        assertTrue(Desempenho.aquecendo(inicio + 2 * 60_000 + 59_000, inicio))
        assertFalse(Desempenho.aquecendo(inicio + 3 * 60_000, inicio))
        assertFalse(Desempenho.aquecendo(inicio + 18 * 60_000, inicio))
        val tv = CodeSource.file("DesempenhoTv.kt").readText()
        assertTrue("aquecimento não publica", "Desempenho.aquecendo(obsInicio, android.os.Process.getStartUptimeMillis())" in tv)
    }

    @Test fun versaoSemAotNaoViraSlowHome() {
        // Sala 03/12: 53% e 35% de lentos 4 e 6 min depois de o processo da versão nova subir, aot ainda "not_yet".
        assertFalse(Desempenho.viraSinal("not_yet", 6 * 60_000L))
        assertFalse("compilada, processo ainda o velho", Desempenho.viraSinal("pending_restart", 20 * 60_000L))
        assertTrue(Desempenho.viraSinal("running", 4 * 60_000L))
        assertTrue("sem como saber, conta", Desempenho.viraSinal("unknown", 0L))
        assertTrue("TV sem shell: depois de um dia vale", Desempenho.viraSinal("not_yet", 24 * 3_600_000L))
        // O SLOW_HOME só é publicado depois de conferir a versão (a TV que acabou de ligar segue virando sinal).
        val tv = CodeSource.file("DesempenhoTv.kt").readText()
        val publica = tv.indexOf("ObserverStore.onPublish(ObserverCore.Signal.SLOW_FRAMES_PCT")
        val confere = tv.indexOf("if (!viraSinal(app))")
        assertTrue("confere a versão antes de publicar", confere in 0 until publica)
    }

    @Test fun medidaEmAndamentoSaiAntesDoAlertaEDasLicoes() {
        val tv = CodeSource.file("DesempenhoTv.kt").readText()
        val sai = tv.indexOf("if (medindo) {")
        assertTrue("sai antes de publicar", sai in 0 until tv.indexOf("ObserverStore.onPublish(ObserverCore.Signal.SLOW_FRAMES_PCT"))
        assertTrue("sai antes da lição", sai in 0 until tv.indexOf("SofyLessonsTv.drawRound"))
        assertTrue("a troca também", tv.indexOf("MeasureRunMark.touches(app, trocaDesde") in 0 until tv.indexOf("SofyLessonsTv.switchRound"))
        // Só a lentidão espera: quem cuida de queda, travamento e memória não lê a marca.
        for (f in listOf("SofyLessonsTv.kt", "ObserverStore.kt", "ObserverTv.kt")) assertFalse(f, "MeasureRun" in CodeSource.file(f).readText())
    }

    @Test fun contextoDoSlowHomeLevaRodadaETrilha() {
        val obs = CodeSource.file("ObserverTv.kt").readText()
        assertTrue(".put(\"round\", DesempenhoTv.ultimaRodada)" in obs)
        assertTrue(".put(\"trail\", ScreenTrail.texto())" in obs)
        assertTrue("o mundo vai para a trilha", "ScreenTrail.marcar(\"mundo_\" + c.cat.id, \"Home\")" in CodeSource.file("StripLayer.kt").readText())
    }
}
