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
        "fun MainActivity.montarGaveta(", "fun MainActivity.naGaveta(", "fun MainActivity.abrirGaveta(", "fun MainActivity.fecharGaveta(",
        "fun MainActivity.atualizarFocoDaIlha(", "fun MainActivity.focarBotaoDaIlha(", "GAVETA_VIDRO =",
    )

    /** Os chips (recolher, restaurar, achar os de pé) saíram para HomeIslandDrawerChips.kt (14/12/2026). */
    private val chips = listOf("fun recolherChips(", "fun restaurarChips(", "fun chipsVivos(", "fun limitarTextos(",
        "class ChipGuardado(", "fun recolherChip(", "fun restaurarChip(")

    @Test fun osChipsMoramNoArquivoDeles() {
        val drawer = CodeSource.file("HomeIslandDrawer.kt").readText()
        val pecas = CodeSource.file("HomeIslandDrawerChips.kt").readText()
        chips.forEach {
            assertTrue("sumiu dos chips: $it", it in pecas)
            assertFalse("voltou para HomeIslandDrawer.kt: $it", it in drawer)
        }
        // A gaveta ainda usa os chips do jeito de antes.
        listOf("limitarTextos(pilulas.avisos", "recolherChips(gaveta, novo)", "restaurarChips(g)", "chipsVivos(g)").forEach {
            assertTrue("a gaveta parou de chamar $it", it in drawer)
        }
    }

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
