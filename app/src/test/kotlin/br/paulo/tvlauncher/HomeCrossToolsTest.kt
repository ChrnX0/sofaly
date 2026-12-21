package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O mundo Ferramentas e o menu de segurar OK nos itens do Sofaly moram em HomeCrossTools.kt (refatoração G, 08/12/2026):
 * a atualizarCruz (HomeCrossRefresh.kt) só os chama. Se voltarem a ser escritos lá dentro, a função gigante cresce de novo.
 */
class HomeCrossToolsTest {
    private val tools = CodeSource.file("HomeCrossTools.kt").readText()
    private val refresh = CodeSource.file("HomeCrossRefresh.kt").readText()

    @Test fun asPecasMoramNumArquivoSo() {
        assertTrue(tools.contains("internal fun MainActivity.ferramentasDaCruz(): List<HomeCruz.Item> {"))
        assertTrue(tools.contains("internal fun MainActivity.comMenuDoSofaly(cats: List<HomeCruz.Categoria>): List<HomeCruz.Categoria> {"))
        for (marca in listOf("HomeCruz.Item(\"t:", "wp_trocar_icone", "ferramentas +="))
            assertFalse("voltou para HomeCrossRefresh.kt: $marca", refresh.contains(marca))
        assertTrue("a cruz usa as Ferramentas", refresh.contains("IconeCruz.Tipo.FERRAMENTAS, ferramentasDaCruz())"))
        assertTrue("a cruz põe o menu nos itens", refresh.contains("c.definir(comMenuDoSofaly(cats))"))
    }

    @Test fun oMenuSoTrocaOIconeQuandoOEstiloVale() {
        assertTrue(tools.contains("if (!trocaVale) { menuDoMundo(cat.cat, cat.nome); return@comOpcoes }"))
        assertTrue(tools.contains("if (item.opcoes != null || ic == null) item else item.comOpcoes {"))
    }
}
