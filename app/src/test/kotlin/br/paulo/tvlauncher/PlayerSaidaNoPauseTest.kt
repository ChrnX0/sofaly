package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Revisão v501551 (15/12/2026): a ilha "Voltar para <canal>" não aparecia ao voltar do player para a HOME.
 * O Android retoma a HOME logo depois do onPause do player (A.onPause, B.onResume, A.onStop); o player gravava a
 * saída no onStop, numa thread de disco, e a HOME lia o arquivo antes. A gravação tem de ficar no onPause, na
 * mesma thread (sem `gravar {}`), para estar no disco quando o onResume da HOME lê.
 */
class PlayerSaidaNoPauseTest {
    private val fonte = CodeSource.file("PlayerActivity.kt").readText()

    private fun corpo(assinatura: String): String {
        val i = fonte.indexOf(assinatura)
        assertTrue("$assinatura sumiu do PlayerActivity", i >= 0)
        var nivel = 0
        val inicio = fonte.indexOf('{', i)
        for (j in inicio until fonte.length) {
            when (fonte[j]) { '{' -> nivel++; '}' -> if (--nivel == 0) return fonte.substring(inicio, j + 1) }
        }
        error("chaves desbalanceadas em $assinatura")
    }

    @Test fun saidaMarcadaNoOnPauseSemThread() {
        val pause = corpo("override fun onPause()")
        assertTrue("o onPause tem de marcar a saída", "PlayerArmazem.marcarSaida(" in pause)
        assertFalse("a marcação do onPause não pode ir para outra thread", Regex("""gravar\s*\{""").containsMatchIn(pause))
        assertTrue("só canal que pode ir para a HOME", "podeIrParaHome" in pause)
    }

    @Test fun onStopNaoMarcaDeNovoAtrasado() {
        assertFalse("marcar no onStop volta a corrida com a HOME", "marcarSaida" in corpo("override fun onStop()"))
    }
}
