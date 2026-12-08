package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Congelar pela tela "Todos os apps" (quem pode, o PIN do dono, congelar, descongelar e abrir, congelar de novo na volta)
 * mora em HomeAppFreeze.kt (refatoração G, 08/12/2026): HomeAllApps.kt fica com a tela; prateleiras, pastas e o menu do card, em HomeAppShelves.kt, HomeAppFolders.kt e HomeAllAppsHost.kt.
 * Guarda contra o congelamento voltar a se espalhar pelos dois arquivos.
 */
class HomeAppFreezeTest {
    private val congelar = listOf(
        "fun MainActivity.podeCongelar(", "fun MainActivity.comPinDoDono(", "fun MainActivity.congelarTodos(",
        "fun MainActivity.abrirCongelado(", "fun MainActivity.recongelarPendentes(",
    )

    @Test fun oCongelamentoMoraNumArquivoSo() {
        val todos = CodeSource.file("HomeAllApps.kt").readText()
        val freeze = CodeSource.file("HomeAppFreeze.kt").readText()
        congelar.forEach {
            assertTrue("sumiu do congelamento: $it", it in freeze)
            assertFalse("voltou para HomeAllApps.kt: $it", it in todos)
        }
    }

    @Test fun congelarPelaTelaAindaPedeOPinQuandoArriscado() {
        val freeze = CodeSource.file("HomeAppFreeze.kt").readText()
        val congelarTodos = freeze.substringAfter("internal fun MainActivity.congelarTodos(").substringBefore("\n}")
        assertTrue("congelar sem ficha segura não pede mais o PIN", "if (MenuApp.ocultarPedePin(risco)) comPinDoDono(" in congelarTodos)
        val host = CodeSource.file("HomeAllAppsHost.kt").readText()
        val menu = host.substringAfter("internal fun MainActivity.menuTodos(").substringBefore("\n}")
        assertTrue("o menu não oferece mais congelar só quando pode", "if (podeCongelar() && !EntradasTv.eh(p))" in menu)
    }
}
