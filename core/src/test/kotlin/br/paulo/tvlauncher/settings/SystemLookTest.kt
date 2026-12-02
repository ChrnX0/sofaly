package br.paulo.tvlauncher.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** O tema do sistema (28/11/2026) e a cor exclusiva de cada ícone. */
class SystemLookTest {
    @Test fun vidroColoridoVemDeFabrica() {
        assertEquals(SystemLook.GLASS_COLOR, SystemLook.PADRAO)
        assertEquals(SystemLook.GLASS_COLOR, SystemLook.deNumero(-1))
        assertEquals(SystemLook.GLASS_COLOR, SystemLook.deNumero(7))
        assertEquals(SystemLook.GLASS, SystemLook.deNumero(0))
    }

    @Test fun temaPorPerfil() {
        assertEquals("system_look@ana", SystemLook.chaveDoPerfil("ana"))
        assertEquals("system_look", SystemLook.chaveDoPerfil(""))   // sem perfil: a chave de todos
        // o perfil que já escolheu manda; o que nunca escolheu herda o de todos; ninguém escolheu: o de fábrica
        assertEquals(SystemLook.TILES, SystemLook.escolher(global = 2, doPerfil = 1))
        assertEquals(SystemLook.COZY, SystemLook.escolher(global = 2, doPerfil = -1))
        assertEquals(SystemLook.GLASS, SystemLook.escolher(global = 2, doPerfil = 0))
        assertEquals(SystemLook.PADRAO, SystemLook.escolher(global = -1, doPerfil = -1))
        assertEquals(SystemLook.PADRAO, SystemLook.escolher(global = 2, doPerfil = 99))   // número velho de perfil: o de fábrica
    }

    /** Foco por perfil (caça 02/12/2026): trocar o tema num perfil não apaga o foco escolhido pelos outros. */
    @Test fun focoPorPerfil() {
        assertEquals("focus_style@ana", FocusStyle.chaveDoPerfil("ana"))
        assertEquals("focus_style", FocusStyle.chaveDoPerfil(""))   // sem perfil: a chave de todos
        // o perfil que escolheu manda; o que nunca escolheu herda o de todos; ninguém escolheu: o do tema
        assertEquals(FocusStyle.BOX, FocusStyle.escolher(global = FocusStyle.LINE.ordinal, doPerfil = FocusStyle.BOX.ordinal, tema = SystemLook.COZY))
        assertEquals(FocusStyle.LINE, FocusStyle.escolher(global = FocusStyle.LINE.ordinal, doPerfil = -1, tema = SystemLook.GLASS))
        assertEquals(FocusStyle.RING, FocusStyle.escolher(global = -1, doPerfil = -1, tema = SystemLook.TILES))
        // o perfil trocou o tema: vale o foco do tema dele, mesmo com um foco escolhido para todos
        assertEquals(FocusStyle.LINE, FocusStyle.escolher(global = FocusStyle.BOX.ordinal, doPerfil = FocusStyle.DO_TEMA, tema = SystemLook.COZY))
    }

    @Test fun nomesDoComandoAdb() {
        assertEquals(SystemLook.GLASS, SystemLook.deNome("vidro"))
        assertEquals(SystemLook.TILES, SystemLook.deNome(" Tiles "))
        assertEquals(SystemLook.COZY, SystemLook.deNome("aconchego"))
        assertNull(SystemLook.deNome("rosa"))
        assertEquals(SystemLook.GLASS_COLOR, SystemLook.deNome("vidro_colorido"))
        // o número gravado de cada tema não muda: o novo entrou no fim
        assertEquals(listOf("GLASS", "TILES", "COZY", "GLASS_COLOR"), SystemLook.entries.map { it.name })
        // Vidro colorido = o vidro do Vidro com o desenho colorido do Aconchego
        assertEquals(SystemLook.GLASS.caixa, SystemLook.GLASS_COLOR.caixa)
        assertTrue(SystemLook.GLASS_COLOR.vidro && SystemLook.GLASS_COLOR.iconeColorido && !SystemLook.GLASS.iconeColorido)
    }

    @Test fun cadaTemaTemSeuFoco() {
        assertEquals(FocusStyle.VEIL, SystemLook.GLASS.focoPadrao)
        assertEquals(FocusStyle.VEIL, SystemLook.GLASS_COLOR.focoPadrao)   // vidro fosco, nunca a placa branca (Paulo, 01/12/2026)
        assertEquals(FocusStyle.RING, SystemLook.TILES.focoPadrao)
        assertEquals(FocusStyle.LINE, SystemLook.COZY.focoPadrao)
        assertTrue(SystemLook.COZY.iconeColorido)
    }

    private fun hsl(c: Int): Pair<Float, Float> {
        val r = (c shr 16 and 255) / 255f; val g = (c shr 8 and 255) / 255f; val b = (c and 255) / 255f
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val d = mx - mn
        val l = (mx + mn) / 2
        val s = if (d == 0f) 0f else d / (1 - Math.abs(2 * l - 1))
        val h = when {
            d == 0f -> 0f
            mx == r -> 60 * (((g - b) / d) % 6)
            mx == g -> 60 * ((b - r) / d + 2)
            else -> 60 * ((r - g) / d + 4)
        }
        return ((h + 360) % 360) to s
    }

    private fun lum(c: Int): Double {
        fun f(x: Int): Double { val v = x / 255.0; return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }
        return 0.2126 * f(c shr 16 and 255) + 0.7152 * f(c shr 8 and 255) + 0.0722 * f(c and 255)
    }

    @Test fun paletaSemRosaSemLaranjaDaMarcaEComLeitura() {
        val caixa = lum(0xFF2C2925.toInt())
        for (c in IconPalette.TODAS) {
            val (h, s) = hsl(c)
            val nome = Integer.toHexString(c)
            assertTrue("$nome é rosa/magenta (matiz $h)", s < 0.25f || h !in 285f..350f)
            assertTrue("$nome parece o laranja da marca (matiz $h)", s < 0.5f || h !in 10f..32f)
            assertTrue("$nome some na caixa grafite", (lum(c) + 0.05) / (caixa + 0.05) >= 4.5)
        }
    }

    @Test fun iconeNovoGanhaSempreAMesmaCor() {
        assertEquals(IconPalette.CEU, IconPalette.cor("wifi"))
        assertEquals(IconPalette.cor("um-icone-novo"), IconPalette.cor("UM-ICONE-NOVO"))
        assertTrue(IconPalette.cor("um-icone-novo") in IconPalette.TODAS)
    }

    /** Painel web: na coluna da navegação (17 primeiros) duas vizinhas nunca repetem; os do mesmo papel da TV, a mesma cor. */
    @Test fun painelComCorPorIcone() {
        val nav = IconPalette.ICONES_PAINEL.take(17).map { IconPalette.corDoPainel(it) }
        nav.zipWithNext().forEachIndexed { i, (a, b) -> assertTrue("vizinhas $i iguais", a != b) }
        for (id in listOf("tv", "config", "rede", "familia", "energia", "casa")) assertEquals(id, IconPalette.cor(id), IconPalette.corDoPainel(id))
    }
}
