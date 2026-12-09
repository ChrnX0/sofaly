package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Central de jogos: `controlesComBateria()` faz uma chamada binder por aparelho de entrada (e uma por controle para a
 * bateria). Ela não roda na thread da tela: só dentro de `Fundo.rodar`, e a prateleira "No sofá" lê a lista guardada.
 */
class JogosControlesForaDaTelaTest {
    private val fonte = CodeSource.file("JogosActivity.kt").readText()

    @Test fun leituraSoAcontecePeloFundo() {
        val chamadas = Regex("""controlesComBateria\(\)""").findAll(fonte).toList()
        assertEquals("uma única chamada", 1, chamadas.size)
        val antes = fonte.substring(0, chamadas[0].range.first)
        val inicio = antes.lastIndexOf("Fundo.rodar(")
        assertTrue("a chamada fica dentro de Fundo.rodar", inicio >= 0 && !antes.substring(inicio).contains("\n    }\n"))
    }

    @Test fun prateleiraNaoLeOSistema() {
        val corpo = fonte.substringAfter("private fun prateleiraSofa()").substringBefore("private fun prateleiraOpcoes()")
        assertTrue(corpo.contains("controles ?: return null"))
        assertTrue("sem leitura a prateleira não aparece (sem piscar Parear)", fonte.contains("listOfNotNull(prateleiraSofa()"))
        assertTrue(!corpo.contains("JogosTv."))
    }

    @Test fun ouvinteDeControlesNaoMontaNaThreadDaTelaComLeituraSincrona() {
        val ouvinte = fonte.substringAfter("val ouvinteControles").substringBefore("private val repetirTurma")
        assertEquals(3, Regex("""= lerControles\(\)""").findAll(ouvinte).count())
    }
}
