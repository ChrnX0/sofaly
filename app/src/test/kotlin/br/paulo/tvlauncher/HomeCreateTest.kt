package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O corpo do onCreate (depois do desvio para o modo seguro) mora em home/HomeCreate.kt (refatoração G, 08/12/2026): na
 * MainActivity ficam a marca de início, o super, a retomada pelo ícone, o desvio e a chamada. Guarda que nada voltou e que
 * a ordem de antes continua lá.
 */
class HomeCreateTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val criar get() = CodeSource.file("HomeCreate.kt").readText()
        .substringAfter("internal fun MainActivity.montarHome() {").substringBefore("private fun MainActivity.mapasNaRegua()")

    @Test fun aMainActivitySoChama() {
        val c = home.substringAfter("override fun onCreate(savedInstanceState: Bundle?) {").substringBefore("\n    }\n")
            .lines().map { it.trim().substringBefore("   //") }.filter { it.isNotEmpty() && !it.startsWith("//") }
        assertEquals(listOf("br.paulo.tvlauncher.observer.StartupTrace.marcar(\"home_onCreate\")", "super.onCreate(savedInstanceState)",
            "retomarSeAbertoPeloIcone(intent)", "if (ModoSeguro.desviar(this)) { desviadaParaSegura = true; return }", "montarHome()"), c)
        for (x in listOf("VigiaDesfazer.ligar(", "setContentView(", "SplashOverlay.show(", "HomeDrawDebug.aoMudar", "TesteHome.aplicar = aplicarTesteHome",
                "servicosAoAbrir()", "fun mapasNaRegua"))
            assertFalse("$x voltou à MainActivity (vai em HomeCreate)", home.contains(x))
    }

    @Test fun mesmaOrdemDeAntes() {
        val ordem = listOf("VigiaDesfazer.ligar(", "DesempenhoTv.criou()", "mapasNaRegua()", "tema = Tema.atual(this)",
            "aparencia.assinaturaFundo =", "aparencia.idiomaMontado =", "aparencia.assinaturaLayout =",
            "Extras.ouvir(this, tarefasPrevia.ouvinteAjuste)", "marcar(\"home_antes_da_tela\")", "setContentView(montarTela())",
            "marcar(\"home_tela_montada\")", "if (!splashBootDecidido)", "ouvintesJanela.focus", "ouvintesJanela.preDraw",
            "HomeDrawDebug.aoMudar", "TesteHome.aplicar = aplicarTesteHome", "aplicarTeste()", "window.setBackgroundDrawable(null)",
            "servicosAoAbrir()", "marcar(\"home_onCreate_fim\")")
        val c = criar
        val pos = ordem.map { c.indexOf(it) }
        assertTrue("faltou: ${ordem.filterIndexed { i, _ -> pos[i] < 0 }}", pos.all { it >= 0 })
        assertEquals(pos.sorted(), pos)
    }
}
