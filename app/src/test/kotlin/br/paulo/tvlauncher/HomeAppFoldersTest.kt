package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pastas e ordem da tela "Todos os apps" (nome dos filtros, abrir, criar, pôr na pasta, menu da pasta, ordenar)
 * moram em HomeAppFolders.kt (refatoração G, 08/12/2026): HomeAllApps.kt fica com a tela; as prateleiras, em HomeAppShelves.kt; o host, em HomeAllAppsHost.kt.
 * Guarda contra as pastas voltarem a se espalhar pelos dois arquivos.
 */
class HomeAppFoldersTest {
    private val pastas = listOf(
        "fun MainActivity.nomeFiltro(", "fun MainActivity.abrirPasta(", "fun MainActivity.novaPasta(",
        "fun MainActivity.porNaPasta(", "fun MainActivity.menuPasta(", "fun MainActivity.ordenarTodos(",
        "fun MainActivity.abrirTodosNaPasta(",
    )

    @Test fun asPastasMoramNumArquivoSo() {
        val todos = CodeSource.file("HomeAllApps.kt").readText()
        val folders = CodeSource.file("HomeAppFolders.kt").readText()
        pastas.forEach {
            assertTrue("sumiu das pastas: $it", it in folders)
            assertFalse("voltou para HomeAllApps.kt: $it", it in todos)
        }
    }

    @Test fun oMenuDaPastaAindaPedeOPinDaTrava() {
        val folders = CodeSource.file("HomeAppFolders.kt").readText()
        val menu = folders.substringAfter("internal fun MainActivity.menuPasta(").substringBefore("\n}")
        assertTrue("o menu da pasta não pede mais o PIN da trava", "if (TravaHome.precisaPin(this)) { TravaHome.comPin(this) { menuPasta(id) }; return }" in menu)
        assertTrue("apagar a pasta deixou de ser a última opção, separada", "separarUltimo = true" in menu)
    }
}
