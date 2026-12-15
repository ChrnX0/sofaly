package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A conta de dp -> pixels mora só em `Dp.kt` (15/12/2026). Antes eram ~80 cópias com arredondamentos diferentes
 * (somando 0,5, truncando, ou só `toInt`). Este portão reprova qualquer função `dp`/`dpi`/`dpf` que calcule a densidade
 * por conta própria: ela tem de chamar `Estilo.dp(ctx, v)`, `Context.dp` ou `Context.dpf`.
 * (O app do celular tem o seu `Visual.dp`, em outro módulo, fora desta regra.)
 */
class DpTest {
    /** `fun dp(...)`, `fun dpi(...)`, `fun dpf(...)` (também de extensão) cuja linha já mede a densidade. */
    private val conta = Regex("""fun\s+(\w+\.)?dp[if]?\s*\([^)]*\)[^\n]*(density|TypedValue|displayMetrics)""")

    @Test
    fun nenhumaTelaFazAContaDeDpPorConta() {
        val fora = CodeSource.all()
            .filter { it.name != "Dp.kt" && !it.path.contains("/celular/") }
            .filter { conta.containsMatchIn(it.readText()) }
            .map { it.name }.sorted().toList()
        assertEquals("conta de dp fora do Dp.kt: use Context.dp / Context.dpf / Estilo.dp", emptyList<String>(), fora)
    }

    @Test
    fun oPortaoPegaACopiaAntigaENaoPegaADelegacao() {
        assert(conta.containsMatchIn("private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()"))
        assert(conta.containsMatchIn("fun dp(v: Int) = (v * d).toInt() // d = displayMetrics.density"))
        assert(conta.containsMatchIn("private fun dp(v: Float) = v * context.resources.displayMetrics.density"))
        assert(!conta.containsMatchIn("private fun dp(v: Int) = Estilo.dp(ctx, v)"))
        assert(!conta.containsMatchIn("private fun dp(v: Float) = context.dpf(v)"))
    }
}
