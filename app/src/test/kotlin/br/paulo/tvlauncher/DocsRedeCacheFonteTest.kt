package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O provedor de documentos precisa esquecer o cache da rede ao apagar (revisão do #788): sem isso, uma pasta apagada e
 * recriada em até 10 s mostra os arquivos velhos. O provedor é um DocumentsProvider (sem teste de unidade), então o
 * teste lê a fonte; a regra em si está em NetListingCacheTest.
 */
class DocsRedeCacheFonteTest {
    private val fonte = CodeSource.file("TvDocumentsProvider.kt").readText()

    private fun corpo(fn: String): String {
        val i = fonte.indexOf("override fun $fn(")
        assertTrue("achou $fn", i >= 0)
        val fim = fonte.indexOf("\n    override fun ", i + 1).let { if (it < 0) fonte.length else it }
        return fonte.substring(i, fim)
    }

    @Test fun apagarEsqueceAPastaEAsDeDentro() {
        // O id em texto é "net:<conta>/caminho" (DocumentIds.Id.toString), o mesmo formato das chaves do cache.
        assertTrue(corpo("deleteDocument").contains("listagensRede.esquecerArvore(i.toString())"))
        assertTrue(corpo("deleteDocument").contains("avisarMudanca(ctx, it)"))
    }

    @Test fun criarListaDeNovoSemCache() {
        assertTrue(corpo("createDocument").contains("listarOuFalhar(ctx, pai, novo = true)"))
    }

    @Test fun avisarMudancaEsqueceOCache() {
        val i = fonte.indexOf("private fun avisarMudanca(")
        assertTrue(fonte.substring(i, minOf(fonte.length, i + 300)).contains("listagensRede.esquecer(pai.toString())"))
    }
}
