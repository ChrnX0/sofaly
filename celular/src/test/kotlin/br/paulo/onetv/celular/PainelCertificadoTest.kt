package br.paulo.onetv.celular

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Caça 14/12/2026: chave da TV trocada. O onReceivedSslError cancelava e o WebView seguia para onReceivedError, que
 * mostrava "A TV não respondeu" (causa errada: a TV respondeu, com outra chave). Agora o aviso diz a causa certa.
 */
class PainelCertificadoTest {
    private val raiz = listOf(File(".."), File(".")).first { File(it, "celular/src/main/kotlin").isDirectory }
    private val fonte = File(raiz, "celular/src/main/kotlin/br/paulo/onetv/celular/PainelActivity.kt").readText()

    @Test fun certificadoRecusadoMostraACausaCerta() {
        val i = fonte.indexOf("override fun onReceivedError")
        assertTrue(i >= 0)
        val erro = fonte.substring(i)
        val j = erro.indexOf("certRecusado")
        assertTrue("onReceivedError confere certRecusado", j >= 0)
        assertTrue("antes de tentar o Tailscale", j < erro.indexOf("enderecoFora"))
        assertTrue("texto da chave trocada", erro.substring(j, erro.indexOf("enderecoFora")).contains("avisarChaveTrocada(view)"))
        assertTrue("só marca quando o endereço é da TV", Regex("if \\(casa\\) certRecusado = true").containsMatchIn(fonte))
        assertTrue("tentar de novo limpa a marca", fonte.substringAfter("private fun tentarDeNovo()").take(200).contains("certRecusado = false"))
    }
}
