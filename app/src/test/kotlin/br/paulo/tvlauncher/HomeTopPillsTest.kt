package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * As pílulas do clima e do "Tocando agora" moram em home/HomeTopPills.kt (refatoração G, 08/12/2026): a montarTela
 * (HomeScreenBuild.kt) só chama e põe cada uma na sua cápsula. Guarda contra a montagem voltar a se espalhar.
 */
class HomeTopPillsTest {
    private val montagem = listOf(
        "climaViews.txtTemp = texto(", "climaViews.iconeEclipse = IconeEclipse(", "tocando.pilula = pilula(",
        "tocando.barras = BarrasSom(",
    )

    @Test fun asPilulasDoTopoMoramNumArquivoSo() {
        val tela = CodeSource.file("HomeScreenBuild.kt").readText()
        val topo = CodeSource.file("HomeTopPills.kt").readText()
        montagem.forEach {
            assertTrue("sumiu de HomeTopPills.kt: $it", it in topo)
            assertFalse("voltou para HomeScreenBuild.kt: $it", it in tela)
        }
        assertTrue("a montarTela deixou de montar o clima", "val blocoClima = montarPilulaClima()" in tela)
        assertTrue("a montarTela deixou de montar o Tocando agora", "    montarPilulaTocando()\n" in tela)
    }

    @Test fun oTocandoAgoraNasceAntesDaCapsula() {
        val tela = CodeSource.file("HomeScreenBuild.kt").readText()
        val pilula = tela.indexOf("    montarPilulaTocando()\n")
        val capsula = tela.indexOf("tocando.capsula = capsula()")
        assertTrue("a cápsula do Tocando agora precisa da pílula pronta", pilula in 0 until capsula)
    }
}
