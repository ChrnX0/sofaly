package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O que a HOME faz com um Intent novo mora em HomeIntents (refatoração G, 08/12/2026); o onNewIntent só chama. */
class HomeIntentsTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val intents get() = CodeSource.file("HomeIntents.kt").readText()
    private val onNewIntent get() = home.substringAfter("override fun onNewIntent(intent: Intent?) {").substringBefore("\n    }\n")
    private val ordem = listOf("TravaCartaoTv.doIntent(intent)?.let { abrir(it); return }",
        "intent.removeExtra(EXTRA_DESCANSAR); descansarAgora(); return }", "intent?.hasCategory(Intent.CATEGORY_HOME) == true",
        "dimmer.acordarPedido()", "focoTopo = null", "voltarAoPerfil = false",
        "cruz?.let { c -> if (todosAbertos) fecharTodos(); if (homeNaFrente) c.home() else c.voltarDoApp(); c.requestFocus() }")

    @Test fun oOnNewIntentSoChama() {
        val c = onNewIntent.lines().map { it.trim().substringBefore("   //") }.filter { it.isNotEmpty() }
        assertEquals(listOf("super.onNewIntent(intent)", "retomarSeAbertoPeloIcone(intent)", "pedidoDoIntent(intent)"), c)
        // focoTopo = null e voltarAoPerfil = false também existem em outros pontos da MainActivity: ficam fora desta conferência.
        for (x in ordem.filterNot { it == "focoTopo = null" || it == "voltarAoPerfil = false" })
            assertFalse("$x voltou à MainActivity (vai em HomeIntents)", home.contains(x))
    }

    @Test fun mesmaOrdemDeAntes() {
        val c = intents.substringAfter("internal fun MainActivity.pedidoDoIntent(intent: Intent?) {")
        var at = -1
        for (x in ordem) {
            val i = c.indexOf(x)
            assertTrue("$x fora de ordem ou ausente", i > at)
            at = i
        }
    }
}
