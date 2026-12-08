package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O mundo Ferramentas e o menu de segurar OK nos itens do Sofaly moram em HomeCrossTools.kt (refatoração G, 08/12/2026):
 * a atualizarCruz (HomeMotion.kt) só os chama. Se voltarem a ser escritos lá dentro, a função gigante cresce de novo.
 */
class HomeCrossToolsTest {
    private val tools = CodeSource.file("HomeCrossTools.kt").readText()
    private val motion = CodeSource.file("HomeMotion.kt").readText()

    @Test fun asPecasMoramNumArquivoSo() {
        assertTrue(tools.contains("internal fun MainActivity.ferramentasDaCruz(): List<HomeCruz.Item> {"))
        assertTrue(tools.contains("internal fun MainActivity.comMenuDoSofaly(cats: List<HomeCruz.Categoria>): List<HomeCruz.Categoria> {"))
        for (marca in listOf("HomeCruz.Item(\"t:", "wp_trocar_icone", "ferramentas +="))
            assertFalse("voltou para HomeMotion.kt: $marca", motion.contains(marca))
        assertTrue("a cruz usa as Ferramentas", motion.contains("IconeCruz.Tipo.FERRAMENTAS, ferramentasDaCruz())"))
        assertTrue("a cruz põe o menu nos itens", motion.contains("c.definir(comMenuDoSofaly(cats))"))
    }

    @Test fun oMenuSoTrocaOIconeQuandoOEstiloVale() {
        assertTrue(tools.contains("if (!trocaVale) { menuDoMundo(cat.cat, cat.nome); return@comOpcoes }"))
        assertTrue(tools.contains("if (item.opcoes != null || ic == null) item else item.comOpcoes {"))
    }
}
