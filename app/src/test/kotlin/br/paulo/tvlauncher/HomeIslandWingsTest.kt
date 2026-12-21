package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * As asas da Ilha moram em HomeIslandWings.kt (refatoração G, 08/12/2026): HomeIsland.kt fica com a montagem da pílula e
 * o botão do evento (a leitura das fontes e o trilho foram para HomeIslandSignals.kt, 14/12/2026). As peças pequenas das
 * asas foram para HomeIslandWingParts.kt (14/12/2026). Guarda para as funções não voltarem nem se espalharem.
 */
class HomeIslandWingsTest {
    private val asas = listOf(
        "fun MainActivity.montarAsas(", "fun MainActivity.asasSoIcones(",
        "fun MainActivity.larguraDoFoco(", "fun MainActivity.asaDeslize(", "ASA_DESLIZE =",
    )
    private val pecas = listOf(
        "fun falaNaHora(", "fun esconderTextos(", "fun compactarSoIcone(", "fun corDoIconeDaAsa(",
        "fun MainActivity.detalheDoFoco(", "class CambioGlyph(",
    )

    @Test fun asAsasMoramNumArquivoSo() {
        val ilha = CodeSource.file("HomeIsland.kt").readText()
        val wings = CodeSource.file("HomeIslandWings.kt").readText()
        asas.forEach {
            assertTrue("sumiu das asas: $it", it in wings)
            assertFalse("voltou para HomeIsland.kt: $it", it in ilha)
        }
    }

    @Test fun asPecasMoramNoArquivoDelas() {
        val ilha = CodeSource.file("HomeIsland.kt").readText()
        val wings = CodeSource.file("HomeIslandWings.kt").readText()
        val partes = CodeSource.file("HomeIslandWingParts.kt").readText()
        pecas.forEach {
            assertTrue("sumiu das peças das asas: $it", it in partes)
            assertFalse("voltou para HomeIslandWings.kt: $it", it in wings)
            assertFalse("voltou para HomeIsland.kt: $it", it in ilha)
        }
        asas.forEach { assertFalse("foi para as peças: $it", it in partes) }
    }

    @Test fun asAsasAindaUsamAsPecas() {
        val soIcones = CodeSource.file("HomeIslandWings.kt").readText()
            .substringAfter("private fun MainActivity.asasSoIcones(").substringBefore("\n}")
        listOf("esconderTextos(", "compactarSoIcone(", "CambioGlyph(", "corDoIconeDaAsa(", "falaNaHora(").forEach {
            assertTrue("as asas não usam mais $it", it in soIcones)
        }
        assertTrue("montarAsas não usa mais o texto do foco", "detalheDoFoco(" in CodeSource.file("HomeIslandWings.kt").readText()
            .substringAfter("internal fun MainActivity.montarAsas(").substringBefore("\n}"))
    }

    @Test fun aIlhaDoCantoAindaMontaAsAsas() {
        val ilha = CodeSource.file("HomeIsland.kt").readText()
        assertTrue("montarIlha não monta mais as asas", "if (canto) montarAsas(topo, pilula)" in ilha)
        val asas = CodeSource.file("HomeIslandWings.kt").readText()
            .substringAfter("internal fun MainActivity.montarAsas(").substringBefore("\n}")
        assertTrue("as asas não deixam só os ícones", "asasSoIcones(esquerda, direita)" in asas)
    }
}
