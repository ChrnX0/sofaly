package br.paulo.onetv.celular

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File

/**
 * dp -> pixels do celular (15/12/2026): uma conta só, [Dp.px], arredondando para o inteiro mais perto como o Android.
 * O primeiro teste roda a conta com densidades reais; o segundo reprova uma cópia nova (um `dp` com densidade fora do Dp.kt).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class DpCelularTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Test fun arredondaParaOInteiroMaisPerto() {
        val dm = ctx.resources.displayMetrics
        val antes = dm.density
        try {
            // 1,5 x 3 = 4,5 -> 5 (somar 0,5 e truncar); só truncar daria 4. 2,625 x 10 = 26,25 -> 26; 2,625 x 3 = 7,875 -> 8.
            dm.density = 1.5f; assertEquals(5, Dp.px(ctx, 3))
            dm.density = 2.625f; assertEquals(26, Dp.px(ctx, 10)); assertEquals(8, Dp.px(ctx, 3))
            dm.density = 1f; assertEquals(24, Dp.px(ctx, 24))
            dm.density = 3f; assertEquals(0, Dp.px(ctx, 0)); assertEquals(-5, Dp.px(ctx, -2)) // -5,5 trunca para -5, igual ao Dp da TV
        } finally { dm.density = antes }
    }

    @Test fun visualDpEIgualADp() {
        val dm = ctx.resources.displayMetrics
        val antes = dm.density
        try {
            dm.density = 2.625f
            for (v in listOf(1, 3, 7, 10, 24, 36)) assertEquals("v=$v", Dp.px(ctx, v), Visual.dp(ctx, v))
        } finally { dm.density = antes }
    }

    @Test fun naoHaCopiaDaContaFora() {
        val raiz = listOf(File("src/main/kotlin"), File("celular/src/main/kotlin")).firstOrNull { it.isDirectory }
        assertTrue("fontes do celular não achados a partir de ${File(".").absolutePath}", raiz != null)
        val copia = Regex("""fun\s+(\w+\.)?dp[if]?\s*\([^)]*\)[^\n]*(density|TypedValue|displayMetrics)""")
        val culpados = raiz!!.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "Dp.kt" }
            .filter { copia.containsMatchIn(it.readText()) }.map { it.name }.toList()
        assertTrue("conta de dp fora do Dp.kt (use Dp.px / Visual.dp): $culpados", culpados.isEmpty())
        // a regex pega a cópia antiga (senão o teste seria enfeite) e não pega a delegação
        assertTrue(copia.containsMatchIn("fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()"))
        assertTrue(!copia.containsMatchIn("fun dp(ctx: Context, v: Int) = Dp.px(ctx, v)"))
    }
}
