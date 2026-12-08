package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A gaveta da Ilha (chips dos itens vivos) mora em HomeIslandDrawer.kt (refatoração G, 08/12/2026): HomeIsland.kt fica
 * com a pílula, as asas e o texto da ilha. Guarda contra a gaveta voltar a se espalhar pelos dois arquivos.
 */
class HomeIslandDrawerTest {
    private val gaveta = listOf(
        "fun MainActivity.montarGaveta(", "fun recolherChips(", "fun restaurarChips(", "fun MainActivity.naGaveta(",
        "fun chipsVivos(", "fun MainActivity.abrirGaveta(", "fun MainActivity.fecharGaveta(",
        "fun MainActivity.atualizarFocoDaIlha(", "fun MainActivity.focarBotaoDaIlha(", "GAVETA_VIDRO =",
    )

    @Test fun aGavetaMoraNumArquivoSo() {
        val ilha = CodeSource.file("HomeIsland.kt").readText()
        val drawer = CodeSource.file("HomeIslandDrawer.kt").readText()
        gaveta.forEach {
            assertTrue("sumiu da gaveta: $it", it in drawer)
            assertFalse("voltou para HomeIsland.kt: $it", it in ilha)
        }
    }

    @Test fun asAsasAindaMontamAGaveta() {
        // As asas saíram para HomeIslandWings.kt (refatoração G, 08/12/2026).
        val asas = CodeSource.file("HomeIslandWings.kt").readText().substringAfter("internal fun MainActivity.montarAsas(").substringBefore("\n}")
        assertTrue("as asas não montam mais a gaveta", "montarGaveta(" in asas)
    }
}
