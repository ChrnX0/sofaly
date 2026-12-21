package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * "Transmitir" no VOD para arquivo da rede/pendrive (04/12/2026): a linha do menu só aparece com [podeTransmitir] e reaproveita os
 * textos do Cast que já estão em todas as línguas (nenhum texto novo). Não prova o envio de verdade (precisa de SMB e Chromecast).
 */
class CastArquivoDaRedeTest {
    @Test fun linhaDoMenuSoApareceComArquivoDePasta() {
        val menus = CodeSource.file("VodMenus.kt").readText()
        val i = menus.indexOf("podeTransmitir()")
        assertTrue("falta a guarda podeTransmitir() no menuMais", i > 0)
        assertTrue(menus.substring(i, i + 400).contains("transmitirParaTv()"))
    }

    @Test fun textosDoCastExistemEmTodasAsLinguas() {
        val res = File(CodeSource.repo, "app/src/main/res")
        val pastas = res.listFiles().orEmpty().filter { it.isDirectory && it.name.startsWith("values") && File(it, "strings_cast.xml").exists() }
        assertTrue("poucas línguas: ${pastas.size}", pastas.size >= 26)
        for (p in pastas) {
            val x = File(p, "strings_cast.xml").readText()
            for (k in listOf("cast_menu", "cast_parar", "cast_buscando", "cast_nao_da")) assertTrue("${p.name} sem $k", "name=\"$k\"" in x)
        }
    }
}
