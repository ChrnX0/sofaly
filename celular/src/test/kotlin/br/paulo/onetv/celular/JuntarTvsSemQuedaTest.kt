package br.paulo.onetv.celular

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Caça 10/12/2026: "Ligar duas TVs" roda numa Thread solta; uma exceção ali derrubava o app em vez de dizer "falhou". */
class JuntarTvsSemQuedaTest {
    private val raiz = listOf(File(".."), File(".")).first { File(it, "celular/src/main/kotlin").isDirectory }
    private val fonte = File(raiz, "celular/src/main/kotlin/br/paulo/onetv/celular/TvsActivity.kt").readText()

    @Test fun envioDoJuntarTvsFicaDentroDeRunCatching() {
        val i = fonte.indexOf("private fun juntarTvs(")
        val trecho = fonte.substring(i, fonte.indexOf("private fun avisar(", i))
        val tentativa = trecho.indexOf("runCatching")
        assertTrue("o envio precisa estar num runCatching", tentativa >= 0)
        assertTrue("apresentar dentro dele", trecho.indexOf("RelayCelular.apresentar") > tentativa)
        assertTrue("enviar dentro dele", trecho.indexOf("RelayCelular.enviar") > tentativa)
        assertTrue("falha vira false (aviso 'falhou')", trecho.contains(".getOrDefault(false)"))
    }
}
