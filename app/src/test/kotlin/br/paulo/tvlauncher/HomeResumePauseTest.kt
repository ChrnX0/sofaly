package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O corpo do onResume e do onPause mora em home/HomeResumePause.kt (refatoração G, 08/12/2026): na MainActivity ficam só
 * o super e a chamada. Guarda que nada voltou e que a ordem de antes continua lá.
 */
class HomeResumePauseTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val par get() = CodeSource.file("HomeResumePause.kt").readText()
    private val volta get() = par.substringAfter("internal fun MainActivity.voltarAFrente() {").substringBefore("internal fun MainActivity.sairDaFrente()")
    private val saida get() = par.substringAfter("internal fun MainActivity.sairDaFrente() {")

    private fun corpo(cabeca: String) = home.substringAfter(cabeca).substringBefore("\n    }\n")
        .lines().map { it.trim().substringBefore("   //") }.filter { it.isNotEmpty() }

    @Test fun aMainActivitySoChama() {
        assertEquals(listOf("br.paulo.tvlauncher.observer.StartupTrace.marcar(\"home_onResume\")", "super.onResume()", "voltarAFrente()"),
            corpo("override fun onResume() {"))
        assertEquals(listOf("super.onPause()", "sairDaFrente()"), corpo("override fun onPause() {"))
        for (x in listOf("motivoDeRecriar()", "ModoSimples.ligado(this)", "dimmer.resume()", "dimmer.pause()", "ligarPilulasEClima()",
                "soltarPilulasEClima()", "servicosAoVoltar()", "FOCO_TOPO_VALE_MS)", "capa.parar()"))
            assertFalse("$x voltou à MainActivity (vai em HomeResumePause)", home.contains(x))
    }

    @Test fun mesmaOrdemDeAntes() {
        fun emOrdem(texto: String, ordem: List<String>) {
            val pos = ordem.map { texto.indexOf(it) }
            assertTrue("faltou: ${ordem.filterIndexed { i, _ -> pos[i] < 0 }}", pos.all { it >= 0 })
            assertEquals(pos.sorted(), pos)
        }
        emOrdem(volta, listOf("parada = false", "EXTRA_DESCANSAR", "recriarPendente?.let", "desligarPrevia()", "homeNaFrente = true",
            "dimmer.resume()", "TravaCartaoTv.doIntent(intent)", "SonsCruz.naFrente = true", "if (desviadaParaSegura) return",
            "ModoSeguro.aoRetomarHome(this)", "motivoDeRecriar()?.let { recriar(it); return }", "ModoSimples.ligado(this)",
            "ligarMovimento()", "preencherApps()", "preencherContinuar()", "talvezPerguntarQuemVe()", "FOCO_TOPO_VALE_MS",
            "ligarPilulasEClima()", "avaliarSemInternet()", "servicosAoVoltar()"))
        emOrdem(saida, listOf("ligarPrevia()", "homeNaFrente = false", "dimmer.pause()", "SonsCruz.naFrente = false",
            "if (desviadaParaSegura) return", "focoTopo = currentFocus", "pausadaEm = android.os.SystemClock.elapsedRealtime()",
            "if (capaPronta) capa.parar()", "soltarPilulasEClima()", "menuAberto?.dismiss()"))
    }
}
