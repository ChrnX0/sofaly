package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Os quatro mundos da cruz (Assistir, Ouvir, Jogar, Aplicativos) saíram da atualizarCruz para HomeCrossWorlds.kt
 * (refatoração G, 14/12/2026), e o que eles dividem (programa no ar, apps de cada mundo, Continuar) ficou na
 * MontagemCruz de HomeCrossRefresh.kt. Guarda contra os mundos voltarem para a função gigante e contra a
 * atualizarCruz esquecer de chamar algum (o mundo some da HOME sem erro nenhum).
 */
class HomeCrossWorldsTest {
    private val refresh = CodeSource.file("HomeCrossRefresh.kt").readText()
    private val worlds = CodeSource.file("HomeCrossWorlds.kt").readText()
    private val mundos = listOf("assistirNaCruz", "ouvirNaCruz", "jogarNaCruz", "aplicativosNaCruz")

    @Test fun cadaMundoNoSeuArquivo() {
        assertTrue("a MontagemCruz sumiu de HomeCrossRefresh.kt", "internal class MontagemCruz(val a: MainActivity)" in refresh)
        for (m in mundos) {
            assertTrue("sumiu de HomeCrossWorlds.kt: $m", "internal fun MontagemCruz.$m()" in worlds)
            assertFalse("voltou para HomeCrossRefresh.kt: $m", "fun MontagemCruz.$m(" in refresh)
        }
    }

    @Test fun aAtualizarCruzChamaOsMundosNaOrdem() {
        val corpo = refresh.substringAfter("internal fun MainActivity.atualizarCruz() {").substringBefore("\n}")
        val posicoes = (listOf("IconeCruz.Tipo.FERRAMENTAS") + mundos.map { "m.$it()" }).map { corpo.indexOf(it) }
        assertTrue("falta chamar algum mundo: $posicoes", posicoes.all { it >= 0 })
        assertTrue("a ordem dos mundos mudou: $posicoes", posicoes == posicoes.sorted())
    }
}
