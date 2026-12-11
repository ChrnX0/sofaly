package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.BottomBar
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.home.IconeCruz
import br.paulo.tvlauncher.home.LayoutHome
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Cores dos ícones" (Aparência > Início, 10/12/2026): padrão com a cor de cada mundo, ou um tom só para tudo. */
class CorUnicaTest {
    @After fun volta() { IconeCruz.corUnica = null }

    @Test fun padraoSaoAsCoresDoSofaly() {
        assertEquals(LayoutHome.CorIcones.SOFALY, LayoutHome.corIcones(0))
        assertNull(LayoutHome.CorIcones.SOFALY.cor)
        assertEquals(LayoutHome.CorIcones.SOFALY, LayoutHome.corIcones(99))   // número velho ou estranho: o padrão
        val mundos = CruzLogica.Categoria.entries.map { BottomBar.cor(it) }.toSet()
        assertTrue("cada mundo com a sua cor", mundos.size >= 4)
    }

    @Test fun corUnicaPintaTodosOsIconesEMundos() {
        for (c in LayoutHome.CorIcones.entries.filter { it.cor != null }) {
            IconeCruz.corUnica = c.cor
            assertEquals(setOf(c.cor), IconeCruz.Tipo.entries.map { IconeCruz.corLinha(it) }.toSet())
            assertEquals(setOf(c.cor), (CruzLogica.Categoria.entries.map { BottomBar.cor(it) } + BottomBar.cor(null)).toSet())
        }
    }

    /** Trocar a cor refaz a HOME ao voltar: sem isso a cruz e o cache dela (HomeCrossIconCache) ficavam com a cor velha. */
    @Test fun trocarCorRefazAHome() {
        val assinatura = CodeSource.file("HomeRecreate.kt").readText()
            .substringAfter("fun MainActivity.assinaturaDoLayout()").substringBefore("fun MainActivity.recriar")
        assertTrue(assinatura.contains("LayoutHome.corIcones(this)"))
    }

    /** Paleta: sem laranja (é da marca e da seleção), sem rosa, e legível no fundo escuro (contraste >= 4.5 com a NIGHT). */
    @Test fun paletaSemLaranjaSemRosaELegivel() {
        for (c in LayoutHome.CorIcones.entries.mapNotNull { it.cor }) {
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
            if (mx - mn > 40) {   // tons com cor; o gelo é neutro
                val h = matiz(r, g, b)
                assertTrue("laranja da marca em %06X".format(c and 0xFFFFFF), h !in 5.0..30.0)
                assertTrue("rosa em %06X".format(c and 0xFFFFFF), h !in 290.0..355.0)
            }
            assertTrue("contraste baixo em %06X".format(c and 0xFFFFFF), contraste(c, DesignTokens.NIGHT) >= 4.5)
        }
    }

    private fun matiz(r: Int, g: Int, b: Int): Double {
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val d = (mx - mn).toDouble()
        val h = when (mx) { r -> ((g - b) / d) % 6; g -> (b - r) / d + 2; else -> (r - g) / d + 4 } * 60
        return if (h < 0) h + 360 else h
    }
    private fun lum(c: Int): Double {
        fun canal(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        return 0.2126 * canal((c shr 16) and 0xFF) + 0.7152 * canal((c shr 8) and 0xFF) + 0.0722 * canal(c and 0xFF)
    }
    private fun contraste(a: Int, b: Int): Double { val x = lum(a); val y = lum(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }
}
