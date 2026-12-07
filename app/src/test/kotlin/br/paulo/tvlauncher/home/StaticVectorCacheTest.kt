package br.paulo.tvlauncher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.image.Images
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Ícones vetoriais parados colados de uma imagem pronta (StaticVectorCache, 07/12/2026, fluidez da HOME): a mesma cara
 * do desenho de traços, a imagem feita uma vez só e refeita quando a cara muda (sem ícone velho na tela), e nada de cache
 * no ícone que está tocando a animação nem com a peça desligada. O canvas de software dos testes não é da placa de
 * vídeo, então [StaticVectorCache.forcar] liga o cache aqui.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class StaticVectorCacheTest {
    private val lado = 96

    @Before fun ligar() { StaticVectorCache.forcar = true; HomeDrawDebug.comando("") }
    @After fun soltar() { StaticVectorCache.forcar = false; HomeDrawDebug.comando("") }

    private fun pintar(d: Drawable, w: Int = lado, h: Int = lado): Bitmap {
        val b = Images.create("teste/StaticVectorCache", w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(b))
        return b
    }

    /** Média e máximo da diferença por canal (0..255, pré-multiplicado) entre duas imagens do mesmo tamanho. */
    private fun diferenca(a: Bitmap, b: Bitmap): Pair<Double, Int> {
        var soma = 0L; var max = 0
        for (y in 0 until a.height) for (x in 0 until a.width) {
            val p = a.getPixel(x, y); val q = b.getPixel(x, y)
            // pré-multiplicado: num pixel quase transparente a cor sozinha não quer dizer nada (alpha 1 com qualquer cor)
            val ap = p ushr 24; val aq = q ushr 24
            for (s in intArrayOf(24, 16, 8, 0)) {
                val vp = if (s == 24) ap else (p ushr s and 0xFF) * ap / 255
                val vq = if (s == 24) aq else (q ushr s and 0xFF) * aq / 255
                val d = abs(vp - vq); soma += d; if (d > max) max = d
            }
        }
        return soma.toDouble() / (a.width * a.height * 4) to max
    }

    private fun mesmaCara(guardado: () -> Drawable) {
        val viaImagem = pintar(guardado())
        StaticVectorCache.forcar = false
        val tracos = pintar(guardado())
        StaticVectorCache.forcar = true
        val (media, max) = diferenca(viaImagem, tracos)
        // A imagem é feita no dobro e reduzida: só a borda dos traços muda um pouco (o miolo é igual).
        assertTrue("diferença média $media (máx. $max) entre a imagem guardada e os traços", media < 2.0 && max < 128)
        assertTrue("ícone vazio", (0 until lado * lado).any { Color.alpha(tracos.getPixel(it % lado, it / lado)) > 0 })
    }

    @Test fun iconeDoCardTemAMesmaCara() = mesmaCara { IconeCruz(IconeCruz.Tipo.FILMES, IconeCruz.Estilo.LINHA).apply { corFixa = DesignTokens.CREAM } }

    @Test fun iconeDoTrilhoTemAMesmaCara() = mesmaCara { WorldGlyph(CruzLogica.Categoria.ASSISTIR, DesignTokens.CREAM, 2.4f) }

    @Test fun feitaUmaVezERefeitaQuandoACaraMuda() {
        val ic = IconeCruz(IconeCruz.Tipo.TV, IconeCruz.Estilo.LINHA).apply { corFixa = DesignTokens.CREAM }
        val b = Images.create("teste/StaticVectorCache", lado, lado, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        ic.setBounds(0, 0, lado, lado)
        repeat(5) { ic.draw(c) }
        assertEquals("5 quadros parados = uma imagem só", 1, ic.guardado.refeitas)
        ic.corFixa = DesignTokens.ORANGE; ic.draw(c)
        assertEquals("cor nova refaz", 2, ic.guardado.refeitas)
        ic.alpha = 120; ic.draw(c)
        assertEquals("alpha novo refaz", 3, ic.guardado.refeitas)
        ic.state = intArrayOf(android.R.attr.state_activated); ic.draw(c)
        assertEquals("aceso (estado) refaz", 4, ic.guardado.refeitas)
        ic.setBounds(0, 0, lado + 10, lado + 10); ic.draw(c)
        assertEquals("tamanho novo refaz", 5, ic.guardado.refeitas)
        ic.setBounds(30, 40, 30 + lado + 10, 40 + lado + 10); ic.draw(c)
        assertEquals("só mudar de lugar não refaz", 5, ic.guardado.refeitas)

        val g = WorldGlyph(CruzLogica.Categoria.OUVIR, DesignTokens.CREAM)
        g.setBounds(0, 0, 32, 32)
        repeat(3) { g.draw(c) }
        g.alpha = 90; g.draw(c)
        assertEquals("trilho: uma imagem e outra com o alpha novo", 2, g.guardado.refeitas)
    }

    @Test fun iconeTocandoAAnimacaoDesenhaOsTracos() {
        val ic = IconeCruz(IconeCruz.Tipo.FILMES, IconeCruz.Estilo.LINHA).apply { corFixa = DesignTokens.CREAM; faseFixa = 0.4f }
        pintar(ic)
        assertEquals("passada tocando não vai para a imagem", 0, ic.guardado.refeitas)
    }

    @Test fun pecaDesligadaVoltaAosTracos() {
        HomeDrawDebug.comando(StaticVectorCache.PECA)
        val ic = IconeCruz(IconeCruz.Tipo.FILMES, IconeCruz.Estilo.LINHA)
        val g = WorldGlyph(CruzLogica.Categoria.JOGAR, DesignTokens.CREAM)
        pintar(ic); pintar(g)
        assertEquals(0, ic.guardado.refeitas)
        assertEquals(0, g.guardado.refeitas)
    }
}
