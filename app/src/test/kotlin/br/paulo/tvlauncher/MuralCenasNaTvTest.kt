package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regra do Paulo (14/12/2026): o celular é atalho, nunca a única porta. O Mural e a criação de Cenas só existiam no
 * painel; agora a TV faz o mesmo e o QR do celular fica dentro da tela da TV ("Ajustar no celular").
 */
class MuralCenasNaTvTest {
    @Test fun configAbreOMuralNaTvEnaoSoOQr() {
        val t = CodeSource.file("ConfigPowerTab.kt").readText()
        assertTrue("a linha do Mural abre o editor na TV", "muralNaTv()" in t)
        assertFalse("o Mural não pode ser só QR", Regex("""linhaQr\([^)]*DestinoPainel\.MURAL""").containsMatchIn(t))
    }

    @Test fun editorDoMuralFazTudoQueOPainelFaz() {
        val t = CodeSource.file("ConfigOnTvMural.kt").readText()
        for (op in listOf("Mural.adicionar", "Mural.remover", "Mural.limparLista", "Mural.marcarLido")) {
            assertTrue("falta $op no editor da TV", op in t)
        }
        assertTrue("o celular continua como atalho", "DestinoPainel.MURAL" in t)
    }

    @Test fun cenasCriaEApagaNaTv() {
        val t = CodeSource.file("CenasActivity.kt").readText()
        assertTrue("criar cena na TV", "Cenas.criar(" in t)
        assertTrue("apagar cena na TV", "Cenas.apagar(" in t)
        assertTrue("o celular continua como atalho", "TvScreens.PANEL_QR" in t && "DestinoPainel.CENAS" in t)
    }

    @Test fun configAbreCenasNaTv() {
        val t = CodeSource.file("ConfigHomeNetworkTab.kt").readText()
        // A linha de Cenas em Configurações abre a tela da TV; o QR do celular fica só como atalho dentro dela.
        assertTrue("linha de Cenas abre a tela da TV", "CenasActivity::class.java" in t)
        assertTrue("Cenas não volta a ser só QR", "linhaQr(c, DestinoPainel.CENAS" !in t)
    }
}
