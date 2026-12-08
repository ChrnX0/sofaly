package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A montagem da cruz da HOME (atualizarCruz e os cartões de plugin de cada mundo) mora em HomeCrossRefresh.kt
 * (refatoração G, 08/12/2026); HomeMotion.kt fica com o movimento e a arte do item. Guarda contra as duas voltarem a se
 * misturar e contra a atualizarCruz perder o "só depois de ler o Continuar" e o foco no fim.
 */
class HomeCrossRefreshTest {
    private val refresh = CodeSource.file("HomeCrossRefresh.kt").readText()
    private val motion = CodeSource.file("HomeMotion.kt").readText()

    @Test fun cadaPecaNoSeuArquivo() {
        for (f in listOf("internal fun MainActivity.atualizarCruz()", "internal fun MainActivity.itensDePlugin(")) {
            assertTrue("sumiu de HomeCrossRefresh.kt: $f", f in refresh)
            assertFalse("voltou para HomeMotion.kt: $f", f in motion)
        }
        for (f in listOf("internal fun MainActivity.ligarMovimento()", "internal fun MainActivity.rebaixarMovimento()",
                "internal fun MainActivity.arteDoItem(", "internal fun MainActivity.semAnimacoes()", "internal fun MainActivity.espelho(")) {
            assertTrue("sumiu de HomeMotion.kt: $f", f in motion)
            assertFalse("foi para HomeCrossRefresh.kt: $f", f in refresh)
        }
    }

    @Test fun aMontagemSoRodaDepoisDoContinuarEAcertaOFoco() {
        val corpo = refresh.substringAfter("internal fun MainActivity.atualizarCruz() {").substringBefore("\n}")
        assertTrue("a cruz não espera mais o Continuar", corpo.contains("if (!continuarCruz.lido) return"))
        assertTrue("a cruz não põe mais o menu nos itens", corpo.contains("c.definir(comMenuDoSofaly(cats))"))
        assertTrue("o foco inicial na barra sumiu", corpo.contains("if (focoInicialNaTv && !todosAbertos)"))
    }
}
