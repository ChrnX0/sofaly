package br.paulo.tvlauncher

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Na Play a IA conectada não usa a Acessibilidade (PlayPolicy.aiMayUseAccessibility): o aviso não pode dizer que um assistente pede captura, leitura e toque. */
class AcessibilidadeAvisoPlayTest {
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    @Test fun telaEscolheOTextoDaPlay() {
        val k = CodeSource.file("AcessibilidadeAvisoActivity.kt").readText()
        assertTrue(k.contains("if (BuildConfig.PLAY) R.string.acc_aviso_texto_play else R.string.acc_aviso_texto"))
    }

    @Test fun todasAsLinguasTemOTextoDaPlayDiferenteDoNormal() {
        val pastas = res.listFiles { d -> d.isDirectory && File(d, "strings_acc_aviso.xml").isFile }!!
        assertTrue("poucas línguas: ${pastas.size}", pastas.size >= 28)
        val re = { n: String -> Regex("""<string name="$n">([^<]+)</string>""") }
        for (d in pastas) {
            val play = File(d, "strings_acc_aviso_play.xml")
            assertTrue("${d.name} sem strings_acc_aviso_play.xml", play.isFile)
            val t = re("acc_aviso_texto_play").find(play.readText())?.groupValues?.get(1)
            val n = re("acc_aviso_texto").find(File(d, "strings_acc_aviso.xml").readText())?.groupValues?.get(1)
            assertTrue("${d.name} sem texto da Play", t != null && t.length > 60)
            assertTrue("${d.name}: texto da Play igual ao normal", t != n)
        }
    }
}
