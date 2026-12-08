package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O par liga/solta das pílulas e do clima mora em HomeForegroundTasks (refatoração G, 08/12/2026); onResume e onPause só chamam. */
class HomeForegroundTasksTest {
    private val par get() = CodeSource.file("HomeForegroundTasks.kt").readText()
    // Os corpos do onResume e do onPause moram em HomeResumePause (08/12/2026).
    private val onResume get() = CodeSource.file("HomeResumePause.kt").readText().substringAfter("internal fun MainActivity.voltarAFrente()").substringBefore("internal fun MainActivity.sairDaFrente()")
    private val onPause get() = CodeSource.file("HomeResumePause.kt").readText().substringAfter("internal fun MainActivity.sairDaFrente()")
    private val ligar get() = par.substringAfter("internal fun MainActivity.ligarPilulasEClima()").substringBefore("internal fun MainActivity.soltarPilulasEClima()")
    private val soltar get() = par.substringAfter("internal fun MainActivity.soltarPilulasEClima()")

    @Test fun onResumeEOnPauseChamamNoMesmoPonto() {
        val r = onResume
        val p = onPause
        for (x in listOf("mostrarClimaSalvo()", "ui.post(tarefasClima.", "ui.post(tarefasPilulas.", "atualizarPilula",
                "registerOnSharedPreferenceChangeListener(", "vigiarRedeParaClima()"))
            assertFalse("$x voltou ao onResume (vai em HomeForegroundTasks)", r.contains(x))
        for (x in listOf("ui.removeCallbacks(tarefasClima.", "ui.removeCallbacks(tarefasPilulas.", "vigiaTocando.desligar()",
                "unregisterOnSharedPreferenceChangeListener(", "pararVigiaRede()"))
            assertFalse("$x voltou ao onPause (vai em HomeForegroundTasks)", p.contains(x))
        assertEquals(1, Regex("""ligarPilulasEClima\(\)""").findAll(r).count())
        assertEquals(1, Regex("""soltarPilulasEClima\(\)""").findAll(p).count())
        // Mesma ordem de antes: depois do foco da volta e antes do vigia da internet; no onPause, depois da capa e antes dele.
        assertTrue(r.indexOf("focoTopo?.requestFocus()") < r.indexOf("ligarPilulasEClima()"))
        assertTrue(r.indexOf("ligarPilulasEClima()") < r.indexOf("avaliarSemInternet()"))
        assertTrue(p.indexOf("capa.parar()") < p.indexOf("soltarPilulasEClima()"))
        assertTrue(p.indexOf("soltarPilulasEClima()") < p.indexOf("ui.removeCallbacks(tarefaSemInternet)"))
    }

    @Test fun oParGuardaAOrdemInterna() {
        fun emOrdem(texto: String, ordem: List<String>) {
            val pos = ordem.map { texto.indexOf(it) }
            assertTrue("faltou: ${ordem.filterIndexed { i, _ -> pos[i] < 0 }}", pos.all { it >= 0 })
            assertEquals(pos.sorted(), pos)
        }
        emOrdem(ligar, listOf("mostrarClimaSalvo()", "ui.post(tarefasClima.clima)", "ui.post(tarefasClima.eclipse)",
            "ui.post(tarefasPilulas.timer)", "tarefasPilulas.vigiaTocando.ligar()", "atualizarPilulaAlarme()",
            "atualizarPilulaVencimento()", "atualizarPilulaJogo()", "atualizarPilulaAniversario()",
            "atualizarPilulasCartoes(buscar = true)", "register", "vigiarRedeParaClima()"))
        emOrdem(soltar, listOf("ui.removeCallbacks(tarefasClima.clima)", "ui.removeCallbacks(tarefasClima.buscaPorLugar)",
            "ui.removeCallbacks(tarefasClima.eclipse)", "ui.removeCallbacks(tarefasPilulas.timer)",
            "ui.removeCallbacks(tarefasPilulas.tocando)", "tarefasPilulas.vigiaTocando.desligar()", "unregister", "pararVigiaRede()"))
    }

    /** Todo ouvinte que o ligar registra, o soltar tira, da mesma preferência. */
    @Test fun todoOuvinteRegistradoESolto() {
        val reg = Regex("""getSharedPreferences\((Prefs\.\w+), MODE_PRIVATE\)\.registerOnSharedPreferenceChangeListener\(([\w.]+)\)""")
        val des = Regex("""getSharedPreferences\((Prefs\.\w+), MODE_PRIVATE\)\.unregisterOnSharedPreferenceChangeListener\(([\w.]+)\)""")
        val ligados = reg.findAll(ligar).map { it.groupValues[1] + "|" + it.groupValues[2] }.toList()
        val soltos = des.findAll(soltar).map { it.groupValues[1] + "|" + it.groupValues[2] }.toList()
        assertEquals(3, ligados.size)
        assertEquals(ligados, soltos)
    }
}
