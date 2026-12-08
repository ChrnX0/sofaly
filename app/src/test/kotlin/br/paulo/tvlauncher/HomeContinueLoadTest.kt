package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A carga do Continuar mora em home/HomeContinueLoad.kt (refatoração G, 08/12/2026): HomeCovers.kt fica só com as
 * capas. Guarda contra a carga voltar a se espalhar.
 */
class HomeContinueLoadTest {
    private val carga = listOf(
        "internal fun MainActivity.preencherContinuar()", "internal fun MainActivity.programasDeAgora(",
        "internal fun MainActivity.atualizarGuiaNoFundo()", "internal fun MainActivity.ultimoLiberado(",
        "internal fun MainActivity.desenharContinuar(",
    )

    @Test fun aCargaDoContinuarMoraNumArquivoSo() {
        val capas = CodeSource.file("HomeCovers.kt").readText()
        val continuar = CodeSource.file("HomeContinueLoad.kt").readText()
        carga.forEach {
            assertTrue("sumiu de HomeContinueLoad.kt: $it", it in continuar)
            assertFalse("voltou para HomeCovers.kt: $it", it in capas)
        }
        assertTrue("as capas ficam em HomeCovers.kt", "internal fun MainActivity.carregarArte(" in capas)
    }

    @Test fun aCargaRodaForaDaTela() {
        val continuar = CodeSource.file("HomeContinueLoad.kt").readText()
        val corpo = continuar.substringAfter("internal fun MainActivity.preencherContinuar() {").substringBefore("\n}\n")
        assertTrue("preencherContinuar lê na fila dos apps", corpo.trimStart().startsWith("filaApps.execute {"))
        assertTrue("o desenho volta à thread da tela", "ui.post { if (!isDestroyed) desenharContinuar(" in corpo)
    }
}
