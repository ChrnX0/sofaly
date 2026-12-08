package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O corpo do onStop e do onDestroy mora em home/HomeStopDestroy.kt (refatoração G, 08/12/2026): na MainActivity ficam só
 * o super e a chamada, na ordem de antes (onStop: super primeiro; onDestroy: super por último). Guarda que nada voltou e
 * que a ordem de antes continua lá.
 */
class HomeStopDestroyTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val par get() = CodeSource.file("HomeStopDestroy.kt").readText()
    private val parar get() = par.substringAfter("internal fun MainActivity.sairDeVista() {").substringBefore("internal fun MainActivity.desmontar()")
    private val fim get() = par.substringAfter("internal fun MainActivity.desmontar() {")

    private fun corpo(cabeca: String) = home.substringAfter(cabeca).substringBefore("\n    }\n")
        .lines().map { it.trim().substringBefore("   //") }.filter { it.isNotEmpty() }

    @Test fun aMainActivitySoChama() {
        assertEquals(listOf("super.onStop()", "sairDeVista()"), corpo("override fun onStop() {"))
        assertEquals(listOf("desmontar()", "super.onDestroy()"), corpo("override fun onDestroy() {"))
        for (x in listOf("parada = true", "GpuTrim.soltar(", "PluginWidgetsTv.esquecer()", "rede.shutdownNow()", "filaApps.shutdown()",
                "ouvintesJanela.soltar()", "removeCallbacksAndMessages(null)", "TesteHome.aplicar = null"))
            assertFalse("$x voltou à MainActivity (vai em HomeStopDestroy)", home.contains(x))
    }

    @Test fun mesmaOrdemDeAntes() {
        fun emOrdem(texto: String, ordem: List<String>) {
            val pos = ordem.map { texto.indexOf(it) }
            assertTrue("faltou: ${ordem.filterIndexed { i, _ -> pos[i] < 0 }}", pos.all { it >= 0 })
            assertEquals(pos.sorted(), pos)
        }
        emOrdem(parar, listOf("parada = true", "desligarPrevia()", "trancarEscondidos()",
            "if (!isChangingConfigurations) br.paulo.tvlauncher.home.GpuTrim.soltar(Memoria.GPU_HOME_ESCONDIDA"))
        emOrdem(fim, listOf("if (TesteHome.aplicar === aplicarTesteHome) TesteHome.aplicar = null", "PluginWidgetsTv.esquecer()",
            "desligarPrevia()", "Extras.parar(this, tarefasPrevia.ouvinteAjuste)", "BackgroundStyle.proximoFundo = null",
            "telaEstado.vigiaTela = null", "rede.shutdownNow()", "ui.removeCallbacks(tarefasPilulas.tocando)", "ouvintesJanela.soltar()",
            "tarefasPilulas.vigiaTocando.soltar()", "HomeLeakFixes.soltarImagens(window.decorView)", "ui.removeCallbacksAndMessages(null)",
            "filaApps.shutdown()"))
    }
}
