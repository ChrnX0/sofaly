package br.paulo.tvlauncher

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Textos do app que faltam em alguma língua (issue da caçada de 27/11/2026). Sem tradução, o Android mostra o inglês
 * no meio da tela em japonês, alemão... O português tem de estar sempre completo. As outras 26 línguas já têm um
 * atraso conhecido (o teto em test/resources/traducoes-faltando.txt): este teste impede que ele cresça. Quem traduz
 * baixa o teto do arquivo junto (o teste avisa quando dá para baixar).
 */
class TraducoesFaltandoTest {
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val tetoArq = listOf(File("src/test/resources/traducoes-faltando.txt"), File("app/src/test/resources/traducoes-faltando.txt")).first { it.isFile }

    /** Nomes traduzíveis (string, string-array, plurals) de uma pasta values*. */
    private fun nomes(pasta: File): Set<String> {
        val f = DocumentBuilderFactory.newInstance()
        return pasta.listFiles { x -> x.name.endsWith(".xml") }.orEmpty().flatMap { arq ->
            val raiz = f.newDocumentBuilder().parse(arq).documentElement
            val filhos = raiz.childNodes
            (0 until filhos.length).mapNotNull { filhos.item(it) as? Element }
                .filter { it.tagName in setOf("string", "string-array", "plurals") && it.getAttribute("translatable") != "false" }
                .map { it.getAttribute("name") }
        }.toSet()
    }

    @Test fun nenhumaLinguaPerdeMaisTextos() {
        val en = nomes(File(res, "values"))
        val teto = tetoArq.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim().toInt() }
        val linguas = res.listFiles()!!.filter { it.name.startsWith("values-") && File(it, "strings.xml").exists() }
        assertTrue(linguas.size >= 26)
        val podeBaixar = mutableListOf<String>()
        for (d in linguas) {
            val faltam = (en - nomes(d)).sorted()
            val max = teto[d.name] ?: 0
            assertTrue("${d.name}: faltam ${faltam.size} textos (teto $max). Novos sem tradução: " +
                faltam.take(15).joinToString(), faltam.size <= max)
            if (faltam.size < max) podeBaixar += "${d.name}=${faltam.size}"
        }
        if (podeBaixar.isNotEmpty()) println("TraducoesFaltandoTest: dá para baixar o teto: ${podeBaixar.joinToString(" ")}")
        assertEquals("o português nunca fica para trás", 0, teto["values-pt"] ?: 0)
    }

    /** Só os <string> simples (os que o inglês e as línguas partilham), com o texto já sem entidades. */
    private fun textos(pasta: File): Map<String, String> {
        val f = DocumentBuilderFactory.newInstance()
        return pasta.listFiles { x -> x.name.endsWith(".xml") }.orEmpty().flatMap { arq ->
            val filhos = f.newDocumentBuilder().parse(arq).documentElement.childNodes
            (0 until filhos.length).mapNotNull { filhos.item(it) as? Element }
                .filter { it.tagName == "string" && it.getAttribute("translatable") != "false" }
                .map { it.getAttribute("name") to it.textContent }
        }.toMap()
    }

    private val linguasComTexto get() = res.listFiles()!!.filter { it.name.startsWith("values-") && File(it, "strings.xml").exists() }

    /** %1$s, %d... : a tradução tem de usar os mesmos marcadores do inglês (ordem e repetição podem mudar). */
    @Test fun marcadoresIguaisAoIngles() {
        val marca = Regex("""%\d\$[sdf]|%[sdf]""")
        val en = textos(File(res, "values"))
        val erros = mutableListOf<String>()
        for (d in linguasComTexto) for ((k, v) in textos(d)) {
            val ing = en[k] ?: continue
            if (marca.findAll(v).map { it.value }.toSet() != marca.findAll(ing).map { it.value }.toSet()) erros += "${d.name}/$k"
        }
        assertTrue("marcadores diferentes do inglês: " + erros.take(20).joinToString(), erros.isEmpty())
    }

    /** Texto idêntico ao inglês é tradução esquecida (ou cognato/marca legítimo): o teto impede que cresça. */
    @Test fun nenhumaLinguaCopiaMaisDoIngles() {
        val arq = listOf(File("src/test/resources/traducoes-copiadas.txt"), File("app/src/test/resources/traducoes-copiadas.txt")).first { it.isFile }
        val teto = arq.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim().toInt() }
        val en = textos(File(res, "values"))
        val letras = Regex("[A-Za-z]{3,}")
        for (d in linguasComTexto) {
            if (d.name == "values-pt") continue
            val copias = textos(d).filter { (k, v) -> en[k] == v && letras.containsMatchIn(v) }.keys.sorted()
            val max = teto[d.name] ?: 0
            assertTrue("${d.name}: ${copias.size} textos iguais ao inglês (teto $max). Traduza os novos: " +
                copias.take(15).joinToString(), copias.size <= max)
        }
    }
}
