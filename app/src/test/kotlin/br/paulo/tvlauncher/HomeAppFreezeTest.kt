package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.MenuApp
import org.junit.Assert.assertEquals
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

    /** Comportamento: roda a regra com um PIN espião (antes era `contains` no fonte). */
    @Test fun congelarPelaTelaAindaPedeOPinQuandoArriscado() {
        for (risco in listOf("cuidado", "essencial", "sem informação", "")) {
            var pediu = 0; var fez = 0
            MenuApp.congelarComPinSeArriscado(risco, { seguir -> pediu++; assertEquals("nada antes do PIN", 0, fez); seguir() }, { fez++ })
            assertEquals("$risco pede o PIN uma vez", 1, pediu)
            assertEquals("$risco congela depois do PIN", 1, fez)
        }
        var pediu = 0; var fez = 0
        MenuApp.congelarComPinSeArriscado("seguro", { pediu++ }, { fez++ })
        assertEquals("seguro não pede PIN", 0, pediu)
        assertEquals("seguro congela direto", 1, fez)
        // PIN errado: o espião não chama `seguir`, então nada é congelado.
        var congelou = false
        MenuApp.congelarComPinSeArriscado("cuidado", { /* PIN errado */ }, { congelou = true })
        assertFalse("PIN errado não congela", congelou)
    }

    @Test fun oMenuSoOfereceCongelarQuandoPodeEONaoEEntradaDaTv() {
        assertTrue(MenuApp.oferecerCongelar(podeCongelar = true, entradaDaTv = false))
        assertFalse("versão da Play", MenuApp.oferecerCongelar(podeCongelar = false, entradaDaTv = false))
        assertFalse("HDMI não congela", MenuApp.oferecerCongelar(podeCongelar = true, entradaDaTv = true))
        assertFalse(MenuApp.oferecerCongelar(podeCongelar = false, entradaDaTv = true))
    }

    /** O shell ainda não conectou na volta à HOME: o pedido de congelar de novo não pode se perder. */
    @Test fun congelarDeNovoQueFalhouFicaParaAProximaVolta() {
        val naTv = setOf("a", "b")
        assertEquals(setOf("a"), MenuApp.aindaPorCongelar(listOf("a", "saiu"), dono = false) { it in naTv })
        assertEquals("com dono a recusa é do Android", emptySet<String>(), MenuApp.aindaPorCongelar(listOf("a"), dono = true) { it in naTv })
        val c = CodeSource.file("HomeAppFreeze.kt").readText().substringAfter("fun MainActivity.recongelarPendentes(")
        assertTrue("a sobra volta para a lista", c.indexOf("MenuApp.aindaPorCongelar(") in 0 until c.indexOf("putStringSet(\"recongelar\""))
    }
}
