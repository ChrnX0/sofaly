package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Nenhum texto montado no código manda rodar "pm grant" com o nome do pacote escrito à mão (caça às Configurações,
 * 11/12/2026): a tela de DNS mostrava "pm grant br.paulo.tvlauncher ...", o pacote antigo; o comando certo é com o
 * pacote desta instalação (tv.sofaly.launcher). O SemComandoNaTelaTest só olha os textos dos recursos (xml), não os
 * que o código monta.
 */
class ComandoComPacoteFixoTest {
    private val fixo = Regex(""""[^"\n]*pm grant\s+(br\.paulo\.tvlauncher|tv\.sofaly\.launcher)\b""")

    @Test
    fun comandoNaTelaUsaOPacoteDaInstalacao() {
        val achados = CodeSource.all().flatMap { f ->
            f.readLines().withIndex().filter { (_, l) ->
                val t = l.trimStart()
                !t.startsWith("*") && !t.startsWith("//") && !t.startsWith("/*") && fixo.containsMatchIn(l)
            }.map { (i, l) -> "${f.name}:${i + 1}: ${l.trim()}" }
        }.toList()
        assertTrue("Texto com pacote fixo no 'pm grant' (use packageName):\n" + achados.joinToString("\n"), achados.isEmpty())
    }
}
