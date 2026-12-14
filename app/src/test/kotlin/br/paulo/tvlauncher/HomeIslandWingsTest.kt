package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * As asas da Ilha moram em HomeIslandWings.kt (refatoração G, 08/12/2026): HomeIsland.kt fica com a montagem da pílula e
 * o botão do evento (a leitura das fontes e o trilho foram para HomeIslandSignals.kt, 14/12/2026). Guarda para as funções não voltarem nem se espalharem.
 */
class HomeIslandWingsTest {
    private val asas = listOf(
        "fun MainActivity.montarAsas(", "fun MainActivity.asasSoIcones(", "fun falaNaHora(", "fun esconderTextos(",
        "fun compactarSoIcone(", "fun corDoIconeDaAsa(", "fun MainActivity.detalheDoFoco(", "class CambioGlyph(",
        "fun MainActivity.larguraDoFoco(", "fun MainActivity.asaDeslize(", "ASA_DESLIZE =",
    )

    @Test fun asAsasMoramNumArquivoSo() {
        val ilha = CodeSource.file("HomeIsland.kt").readText()
        val wings = CodeSource.file("HomeIslandWings.kt").readText()
        asas.forEach {
            assertTrue("sumiu das asas: $it", it in wings)
            assertFalse("voltou para HomeIsland.kt: $it", it in ilha)
        }
    }

    @Test fun aIlhaDoCantoAindaMontaAsAsas() {
        val ilha = CodeSource.file("HomeIsland.kt").readText()
        assertTrue("montarIlha não monta mais as asas", "if (canto) montarAsas(topo, pilula)" in ilha)
        val asas = CodeSource.file("HomeIslandWings.kt").readText()
            .substringAfter("internal fun MainActivity.montarAsas(").substringBefore("\n}")
        assertTrue("as asas não deixam só os ícones", "asasSoIcones(esquerda, direita)" in asas)
    }
}
