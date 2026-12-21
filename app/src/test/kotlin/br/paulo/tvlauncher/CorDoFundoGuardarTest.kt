package br.paulo.tvlauncher

import android.graphics.Bitmap
import android.graphics.Color
import br.paulo.tvlauncher.settings.CorDoFundo
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.Tema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/**
 * "Cor de destaque tirada do fundo" (checklist 526), do começo ao fim: a pintura do dia (um Bitmap) passa por
 * CorDoFundo.guardar, que reduz e escolhe a cor, e a borda de foco (CorDoFundo.foco) sai dessa cor, clareada.
 * Os pedaços soltos já tinham teste (escolher em IdeiasPesquisaTest, foco em HomeTogglesTest); este junta os dois.
 * Gráficos nativos do Robolectric; como a borda fica na TV de verdade só se vê lá.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class CorDoFundoGuardarTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val branco = 0xFFFFFFFF.toInt()

    private fun pintura(cor: Int) = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).also { it.eraseColor(cor) }

    @Test fun pinturaAzulDaABordaAzulClareadaEDesligadaNaoMuda() {
        Tema.definir(ctx, Tema.GALERIA)
        CorDoFundo.guardar(ctx, pintura(Color.rgb(20, 40, 200)))
        assertEquals("desligada de fábrica: a cor guardada não aparece", branco, CorDoFundo.foco(ctx, branco))

        Extras.definir(ctx, Extras.Chave.COR_DO_FUNDO, true)
        val foco = CorDoFundo.foco(ctx, branco)
        assertNotEquals(branco, foco)
        val r = Color.red(foco); val g = Color.green(foco); val b = Color.blue(foco)
        assertTrue("segue o azul da pintura", b > r && b > g)
        assertTrue("clareada para aparecer no fundo escuro", CorDoFundo.luminancia(r, g, b) >= CorDoFundo.LUMINANCIA_MINIMA)

        CorDoFundo.guardar(ctx, pintura(Color.rgb(200, 30, 20)))
        val vermelho = CorDoFundo.foco(ctx, branco)
        assertTrue("pintura nova troca a cor", Color.red(vermelho) > Color.blue(vermelho))
    }

    @Test fun pinturaCinzaNaoTrocaACorQueJaEstava() {
        Tema.definir(ctx, Tema.GALERIA)
        Extras.definir(ctx, Extras.Chave.COR_DO_FUNDO, true)
        CorDoFundo.guardar(ctx, pintura(Color.rgb(20, 40, 200)))
        val antes = CorDoFundo.foco(ctx, branco)
        CorDoFundo.guardar(ctx, pintura(Color.rgb(128, 128, 128)))
        assertEquals(antes, CorDoFundo.foco(ctx, branco))
    }
}
