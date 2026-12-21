package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * As três telas da previsão moram em PrevisaoPaginas.kt (refatoração G, fase 5, 09/12/2026); PrevisaoActivity.kt fica
 * com o carrossel, a voz e o estado vazio. Guarda contra as telas voltarem para a Activity e contra o curinga do
 * baseline-prof perder o arquivo novo (código fora do perfil roda sem compilar).
 */
class PrevisaoPaginasTest {
    private val tela = CodeSource.file("PrevisaoActivity.kt").readText()
    private val paginas = CodeSource.file("PrevisaoPaginas.kt").readText()

    @Test fun cadaTelaNoArquivoDasPaginas() {
        for (f in listOf("fun PrevisaoActivity.paginaAgora(", "fun PrevisaoActivity.paginaHoras(", "fun PrevisaoActivity.paginaDetalhes(",
                "class PrevisaoQuadro(")) {
            assertTrue("sumiu de PrevisaoPaginas.kt: $f", f in paginas)
            assertFalse("voltou para PrevisaoActivity.kt: $f", f in tela)
        }
        for (marca in listOf("= tela 1:", "= tela 2:", "= tela 3:")) assertFalse("$marca voltou para a Activity", marca in tela)   // o cabeçalho "// ==== tela N:" de cada tela
        val montar = tela.substringAfter("private fun montar(").substringBefore("\n    }\n")
        for (f in listOf("paginaAgora(q", "paginaHoras(q, agora.iconeAgora)", "paginaDetalhes(q)", "nomes[2] = detalhes.titulo", "agora.sofy.start()"))
            assertTrue("montar não usa mais $f", f in montar)
    }

    @Test fun perfilCobreAsPaginas() {
        val perfil = listOf(java.io.File("src/main/baseline-prof.txt"), java.io.File("app/src/main/baseline-prof.txt")).first { it.exists() }.readText()
        assertTrue("PLbr/paulo/tvlauncher/Previsao**;->**(**)**" in perfil)
    }
}
