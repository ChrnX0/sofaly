package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Os serviços que a HOME liga ao ser criada moram em HomeStartupWork (refatoração G, 08/12/2026); o onCreate só chama. */
class HomeStartupWorkTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val abrir get() = CodeSource.file("HomeStartupWork.kt").readText()
    private val onCreateMain get() = home.substringAfter("override fun onCreate(savedInstanceState").substringBefore("override fun onConfigurationChanged(")
    /** O corpo do onCreate depois do desvio para o modo seguro mora em HomeCreate (montarHome) desde 08/12/2026. */
    private val onCreate get() = onCreateMain + CodeSource.file("HomeCreate.kt").readText()
        .substringAfter("internal fun MainActivity.montarHome()").substringBefore("private fun MainActivity.mapasNaRegua()")
    private val ordem = listOf("Privilegio.religarAcessibilidade(this)", "Privilegio.vigiarDepuracaoSemFio(this)", "PrivilegioDO.aplicar(this)",
        "PainelWeb.ajustar(app)", "RelayTv.ajustar(app)", "HistoricoRede.iniciar(app)", "AutoDesligar.iniciar(app)",
        "AcordarComLg.iniciar(app)", "if (Config.SHELL_PROPRIO_DIAG) ShellProprio.diagnosticar(app)", "GuardiaoShizuku.vigiar(app)",
        "GuardiaoShizuku.garantir(app, \"launcher abriu\")", "BoasVindasActivity.talvezMostrar(this)", "VindoDoProjectivyActivity.talvezMostrar(this)")

    @Test fun oOnCreateChamaNoMesmoPonto() {
        val c = onCreate
        for (x in ordem) assertFalse("$x voltou ao onCreate (vai em HomeStartupWork)", c.contains(x))
        assertEquals(1, Regex("""servicosAoAbrir\(\)""").findAll(c).count())
        // Mesmo ponto de antes: depois da tela montada e do fundo da janela, logo antes da última marca do StartupTrace.
        assertTrue(c.indexOf("setContentView(montarTela())") < c.indexOf("servicosAoAbrir()"))
        assertTrue(c.indexOf("window.setBackgroundDrawable(null)") < c.indexOf("servicosAoAbrir()"))
        assertEquals("servicosAoAbrir()", c.substringBefore("StartupTrace.marcar(\"home_onCreate_fim\")").trimEnd()
            .substringBeforeLast("\n").substringAfterLast("\n").trim().substringBefore("   //"))
        // O desvio para o modo seguro sai antes, como sempre: a HOME mínima não liga nada disto.
        assertTrue(c.indexOf("if (ModoSeguro.desviar(this)) { desviadaParaSegura = true; return }") < c.indexOf("servicosAoAbrir()"))
        assertTrue(onCreateMain.indexOf("if (ModoSeguro.desviar(this)) { desviadaParaSegura = true; return }") < onCreateMain.indexOf("montarHome()"))
    }

    @Test fun osServicosGuardamAOrdem() {
        val a = abrir
        val pos = ordem.map { a.indexOf(it) }
        assertTrue("faltou: ${ordem.filterIndexed { i, _ -> pos[i] < 0 }}", pos.all { it >= 0 })
        assertEquals(pos.sorted(), pos)
    }

    /** Rede e vigias não desenham: ficam no bloco do AfterFirstFrame, fora do caminho do 1º quadro (09/12/2026). */
    @Test fun redeSobeDepoisDoPrimeiroQuadro() {
        val bloco = abrir.substringAfter("AfterFirstFrame.run(LauncherApp.ADIAR_MS) {").substringBefore("\n    }")
        for (x in listOf("PainelWeb.ajustar(app)", "RelayTv.ajustar(app)", "HistoricoRede.iniciar(app)", "AutoDesligar.iniciar(app)",
            "AcordarComLg.iniciar(app)")) assertTrue("$x saiu do bloco depois do 1º quadro", bloco.contains(x))
        // Quem mexe em privilégio continua na hora: a acessibilidade e o Device Owner protegem a própria HOME.
        val antes = abrir.substringBefore("AfterFirstFrame.run(")
        for (x in listOf("Privilegio.religarAcessibilidade(this)", "PrivilegioDO.aplicar(this)")) assertTrue(antes.contains(x))
    }

    /**
     * Abertura a frio (ColdOpenDefer, 11/12/2026): a autocura do shell (adb + TLS) espera o 1º quadro da HOME; os
     * assistentes de 1ª abertura continuam na hora (são tela).
     */
    @Test fun shellEsperaOPrimeiroQuadro() {
        val bloco = abrir.substringAfter("ColdOpenDefer.later(LauncherApp.ADIAR_MS) {").substringBefore("\n    }")
        for (x in listOf("ShellProprio.diagnosticar(app)", "GuardiaoShizuku.vigiar(app)", "GuardiaoShizuku.garantir(app, \"launcher abriu\")"))
            assertTrue("$x saiu do bloco do ColdOpenDefer", bloco.contains(x))
        val depois = abrir.substringAfter("ColdOpenDefer.later(LauncherApp.ADIAR_MS) {").substringAfter("\n    }")
        for (x in listOf("BoasVindasActivity.talvezMostrar(this)", "VindoDoProjectivyActivity.talvezMostrar(this)")) assertTrue(depois.contains(x))
    }
}
