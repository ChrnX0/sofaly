package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * HOME devolvida ao Google (HomeHandoverRules): os pontos que seguram ou fixam a HOME têm de passar por
 * Home.segurarHome / HomeHandoverRules, senão o botão "Devolver" some no próximo evento do sistema e a TV briga com a pessoa.
 */
class HomeDevolvidaGuardTest {
    private fun src(nome: String) = CodeSource.file(nome).readText()

    @Test fun botaoHomeEVigiaDeJanelaRespeitamADevolucao() {
        assertTrue(src("BotoesControle.kt").contains("Home.segurarHome"))
        assertFalse("BotoesControle ainda decide só por launcherxAtivo", src("BotoesControle.kt").contains("Home.launcherxAtivo("))
        assertTrue(src("AtualizadoReceiver.kt").contains("Home.segurarHome"))
        assertTrue(src("Home.kt").contains("if (devolvida(ctx)) return"))
    }

    @Test fun donoSoFixaAHomeSeNaoDevolvida() {
        val d = src("PrivilegioDO.kt")
        assertTrue(d.contains("HomeHandoverRules.fixaHomeDoDono(") && d.contains("Home.devolvida(ctx)"))
        assertTrue(d.contains("fun soltarHome") && d.contains("fun reterHome"))
    }

    @Test fun abrirPeloIconeRetoma() {
        val m = src("MainActivity.kt")
        assertTrue(m.contains("fun retomarSeAbertoPeloIcone"))
        assertTrue("onCreate e onNewIntent chamam", Regex("retomarSeAbertoPeloIcone\\(intent\\)").findAll(m).count() >= 2)
    }

    @Test fun explicacaoAntesDeVirarDono() {
        assertTrue(src("VirarDono.kt").contains("R.string.dono_desfazer"))
    }
}
