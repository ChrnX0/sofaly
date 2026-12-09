package br.paulo.onetv.celular

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Falhas do painel no celular que antes eram um `catch` calado (o toque não fazia nada): sem app para escolher arquivos
 * e sem app para abrir um link. Agora cada uma mostra um aviso, e o aviso existe em todos os idiomas do app.
 */
class PainelFalhasSemAvisoTest {
    private val raiz = listOf(File(".."), File(".")).first { File(it, "celular/src/main/kotlin").isDirectory }
    private val res = File(raiz, "celular/src/main/res")
    private val fonte = File(raiz, "celular/src/main/kotlin/br/paulo/onetv/celular/PainelActivity.kt").readText()

    @Test fun seletorDeArquivoQueFalhaAvisa() {
        val i = fonte.indexOf("onShowFileChooser")
        val corpo = fonte.substring(i, fonte.indexOf("@Deprecated", i))
        assertTrue(corpo.contains("R.string.cel_sem_seletor"))
        assertTrue("o retorno ao WebView continua", corpo.contains("cb.onReceiveValue(null)"))
    }

    @Test fun linkQueNaoAbreAvisa() {
        val i = fonte.indexOf("override fun shouldOverrideUrlLoading")
        val corpo = fonte.substring(i, fonte.indexOf("return true", i))
        assertTrue(corpo.contains("R.string.cel_link_nao_abre"))
        assertTrue("sem catch vazio", !corpo.contains("catch (_: Exception) {}"))
    }

    @Test fun avisosExistemEmTodosOsIdiomas() {
        val pastas = res.listFiles { f -> f.isDirectory && f.name.startsWith("values") && File(f, "strings.xml").exists() }!!
        assertTrue("idiomas do app: ${pastas.size}", pastas.size >= 28)
        for (nome in listOf("cel_sem_seletor", "cel_link_nao_abre")) {
            val sem = pastas.filter { !File(it, "strings.xml").readText().contains("name=\"$nome\"") }.map { it.name }
            assertEquals("$nome falta em $sem", emptyList<String>(), sem)
        }
    }
}
