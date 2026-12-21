package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O cabeçalho "Cartões da tela inicial" (Configurações em grupos) abre e recolhe, mas o leitor de tela só ouvia o nome
 * do triângulo ▴/▾ e nunca o estado (Revisão, 16/12/2026). Agora a linha diz EXPAND/COLLAPSE pelo nó de acessibilidade e
 * o leitor ignora os glifos. Teste de código-fonte: trava o contrato sem subir a tela inteira.
 */
class CabecalhoRecolhivelTest {
    @Test
    fun linhaPublicaEstadoDeExpansaoParaOLeitor() {
        val linha = CodeSource.file("ConfigRow.kt").readText()
        assertTrue(linha.contains("ACTION_EXPAND") && linha.contains("ACTION_COLLAPSE"))
        val menu = CodeSource.file("GroupsMenu.kt").readText()
        assertTrue("o cabeçalho tem de atualizar expandido a cada pintura", menu.contains("cab.expandido = aberto"))
    }

    @Test
    fun menuDizQualItemEstaEscolhido() {
        val tela = CodeSource.file("ConfigLauncherActivity.kt").readText()
        assertTrue(tela.contains("t.isSelected = escolhido"))
    }

    @Test
    fun leitorNaoLeOsDoisTriangulos() {
        val leitor = CodeSource.file("StyleReader.kt").readText()
        assertTrue(leitor.contains("[›▸▾▴]"))
        assertFalse(leitor.contains("Regex(\"[›▸▾]\")"))
    }
}
