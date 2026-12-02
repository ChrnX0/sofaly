package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * [Estilo.pedacosSemQuebra]: o que o nome do cartão pode partir ao quebrar a linha. Sem isto, em japonês, chinês e
 * tailandês o nome inteiro contava como uma palavra só e a letra caía para 80% (teste de submenus, 02/12/2026).
 */
class PedacosSemQuebraTest {
    @Test fun espacoEHifenSeparam() {
        assertEquals(listOf("Caça", "palavras", "no", "sofá"), Estilo.pedacosSemQuebra("Caça-palavras no sofá", Locale("pt")))
    }

    @Test fun espacoDeLarguraZeroDepoisDoHifen() {
        assertEquals(listOf("Quebra", "cabeça"), Estilo.pedacosSemQuebra("Quebra-​cabeça", Locale("pt")))
    }

    @Test fun japonesQuebraEntreLetras() {
        val p = Estilo.pedacosSemQuebra("すっきりした画面", Locale.JAPANESE)
        assertTrue("$p", p.size > 1 && p.all { it.length <= 2 })
    }

    @Test fun chinesQuebraEntreIdeogramas() {
        val p = Estilo.pedacosSemQuebra("模式：给我照顾的人", Locale.SIMPLIFIED_CHINESE)
        assertTrue("$p", p.size > 3)
    }

    @Test fun tailandesQuebraPorPalavra() {
        val p = Estilo.pedacosSemQuebra("หน้าจอและพลังงาน", Locale("th"))
        assertTrue("$p", p.size > 1)
    }

    @Test fun palavraLongaContinuaInteira() {
        assertEquals(listOf("Energiatakarékosság"), Estilo.pedacosSemQuebra("Energiatakarékosság", Locale("hu")))
    }
}
