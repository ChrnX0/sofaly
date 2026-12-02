package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Campo de senha ou PIN não lê o que tem dentro: sem nome próprio, o leitor de tela dizia só "campo de edição" (Revisão,
 * 02/12/2026: senhas do Jellyfin e da Pasta compartilhada). Todo campo com inputType de senha dá a ele um
 * contentDescription (a dica ou o título da caixa) a poucas linhas de onde vira senha.
 */
class SenhaTemNomeTest {
    private val senha = Regex("""TYPE_(TEXT|NUMBER)_VARIATION_PASSWORD""")

    @Test fun todoCampoDeSenhaTemNome() {
        val semNome = ArrayList<String>()
        var achados = 0
        for (f in CodeSource.all()) {
            val linhas = f.readLines()
            for ((i, l) in linhas.withIndex()) {
                if (!senha.containsMatchIn(l) || l.trimStart().startsWith("//")) continue
                achados++
                val perto = linhas.subList(maxOf(0, i - 12), minOf(linhas.size, i + 13))
                if (perto.none { "contentDescription" in it }) semNome += "${f.name}:${i + 1}"
            }
        }
        assertTrue("nenhum campo de senha achado: o teste não está lendo o código", achados >= 5)
        assertEquals("Campo de senha sem nome para o leitor de tela (pôr contentDescription = dica ou título):",
            emptyList<String>(), semNome)
    }
}
