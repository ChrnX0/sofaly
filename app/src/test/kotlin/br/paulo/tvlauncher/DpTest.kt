package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

/** O dp arredondado mora só no Dp.kt (15/12/2026): nenhuma tela volta a copiar a mesma linha. */
class DpTest {
    private val copia = Regex("""private fun dp\((v|valor): Int\)(: Int)? = \((v|valor) \* resources\.displayMetrics\.density \+ 0\.5f\)\.toInt\(\)""")

    @Test
    fun nenhumaTelaCopiaODpArredondado() {
        val com = CodeSource.all().filter { copia.containsMatchIn(it.readText()) }.map { it.name }.sorted().toList()
        // Os arquivos do #2152 (telas que voltam do painel) ainda trazem a cópia; saem quando ele for mesclado.
        val tolerados = setOf("AutomacoesActivity.kt")
        assertEquals("cópias do dp arredondado: use Context.dp (Dp.kt)", emptyList<String>(), com.filterNot { it in tolerados })
    }
}
