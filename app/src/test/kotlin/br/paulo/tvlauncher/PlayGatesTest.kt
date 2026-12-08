package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Entradas para recursos que a versão da Play não oferece ([PlayPolicy]) precisam da trava em cada caminho (caça
 * 03/12/2026: a play-test 484734 mostrava o card "TV ao vivo oficial" na HOME, que só sumia no modo infantil).
 * BuildConfig.PLAY é constante nos testes, então a regra é lida no código.
 */
class PlayGatesTest {
    private fun src(nome: String) = CodeSource.file(nome).readText()

    @Test fun cardDaTvOficialSoComOCatalogo() {
        val linha = src("HomeCrossRefresh.kt").lines().first { "assistir += HomeCruz.Item(\"tv-oficial\"" in it }
        assertTrue(linha, "CatalogoOficialConfig.existe()" in linha)
    }

    @Test fun telasDaTvOficialFecham() {
        for (tela in listOf("LiveTvListActivity.kt", "LiveTvActivity.kt")) {
            val s = src(tela)
            val criar = s.substring(s.indexOf("override fun onCreate"))
            val trava = criar.indexOf("CatalogoOficialConfig.existe()")
            assertTrue("$tela sem a trava do catálogo oficial", trava >= 0)
            // A trava vem antes de montar a tela ou abrir o canal.
            val monta = listOf("Estilo.telaLista", "LiveChannels.byId").map { criar.indexOf(it) }.filter { it >= 0 }.min()
            assertTrue("$tela monta antes da trava", trava < monta)
        }
    }
}
