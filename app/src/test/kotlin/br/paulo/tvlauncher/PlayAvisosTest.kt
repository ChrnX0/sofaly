package br.paulo.tvlauncher

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Os avisos da Play completa (08/12/2026): DNS e o que as IAs conectadas podem fazer, traduzidos em todas as línguas. */
class PlayAvisosTest {
    private val chaves = listOf("dns_sobre", "ia_lista_play", "acc_aviso_ia_play")

    @Test fun telasMostramOsAvisos() {
        assertTrue(CodeSource.file("DnsActivity.kt").readText().contains("R.string.dns_sobre"))
        val ia = CodeSource.file("ConectarClaudeActivity.kt").readText()
        assertTrue(ia.contains("if (BuildConfig.PLAY)") && ia.contains("R.string.ia_lista_play"))
        val acc = CodeSource.file("AcessibilidadeAvisoActivity.kt").readText()
        assertTrue(acc.contains("if (BuildConfig.PLAY)") && acc.contains("R.string.acc_aviso_ia_play"))
    }

    @Test fun todasAsLinguasTemOsTres() {
        val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        val pastas = res.listFiles { d -> d.isDirectory && File(d, "strings_play_avisos.xml").isFile }!!
        assertTrue("faltam línguas: ${pastas.size}", pastas.size >= 28)
        for (d in pastas) {
            val x = File(d, "strings_play_avisos.xml").readText()
            for (c in chaves) assertTrue("${d.name} sem $c", Regex("""<string name="$c">[^<]{20,}</string>""").containsMatchIn(x))
        }
    }

    @Test fun avisoDeDnsNaoPrometeBloquearAnuncios() {
        val x = File(listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }, "values/strings_play_avisos.xml").readText()
        assertTrue(!x.contains("block ads", ignoreCase = true) && !x.contains("blocks ads", ignoreCase = true))
    }
}
