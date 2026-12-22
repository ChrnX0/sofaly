package br.paulo.tvlauncher

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Três avisos perderam jargão (#1829 e #1975): "quadros lentos", "(adb)" e o nome do pacote. Eles só aparecem em TV
 * lenta, sem dono ou no pacote antigo, então não dá para conferir na TV de casa: o teste impede que o jargão volte,
 * em qualquer língua.
 */
class TextosSemJargaoTest {
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    /** texto da string [nome] em cada pasta values* que a tem. */
    private fun porLingua(nome: String): Map<String, String> {
        val f = DocumentBuilderFactory.newInstance()
        return res.listFiles { d -> d.name.startsWith("values") }!!.mapNotNull { pasta ->
            pasta.listFiles { x -> x.name.endsWith(".xml") }.orEmpty().firstNotNullOfOrNull { arq ->
                val filhos = f.newDocumentBuilder().parse(arq).documentElement.childNodes
                (0 until filhos.length).mapNotNull { filhos.item(it) as? Element }
                    .firstOrNull { it.getAttribute("name") == nome }?.textContent
            }?.let { pasta.name to it }
        }.toMap()
    }

    private fun nunca(nome: String, jargao: String) {
        val textos = porLingua(nome)
        assertTrue("$nome não achado", textos.size >= 26)
        textos.forEach { (lingua, t) -> assertFalse("$lingua/$nome ainda diz \"$jargao\": $t", t.contains(jargao, ignoreCase = true)) }
    }

    @Test fun soComComputadorNaoFalaEmAdb() = nunca("cfg_so_pc", "adb")

    @Test fun migracaoNaoMostraONomeDoPacote() = nunca("atu_migracao_disponivel", "tv.sofaly")

    @Test fun avisoDeLentidaoNaoFalaEmQuadros() {
        nunca("ds_lento_texto", "quadro")
        nunca("ds_lento_texto", "frame")
    }
}
