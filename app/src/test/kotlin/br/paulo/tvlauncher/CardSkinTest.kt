package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.CardSkin
import br.paulo.tvlauncher.settings.IconPalette
import br.paulo.tvlauncher.settings.SystemLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A pele dos cards da barra única (era das Fileiras, apagadas em 01/12/2026). */
class CardSkinTest {
    /** Tema do sistema nos itens nossos (28/11/2026): cada tema pinta de um jeito. */
    @Test fun temaDoSistemaNosItensNossos() {
        val L = SystemLook.COZY
        val cozy = CardSkin.ownLook(L, "SERIES")
        assertEquals(IconPalette.cor("series"), cozy.tinta)
        assertEquals(null, cozy.placa); assertTrue(cozy.manterNoFoco)
        val tiles = CardSkin.ownLook(SystemLook.TILES, "SERIES")
        assertEquals(IconPalette.cor("series"), tiles.placa)
        assertEquals(DesignTokens.NIGHT, tiles.tinta)
        val glass = CardSkin.ownLook(SystemLook.GLASS, "SERIES")
        assertEquals(SystemLook.GLASS.caixa, glass.placa)
        assertEquals(null, glass.tinta); assertTrue(!glass.manterNoFoco && glass.borda != 0)
        val vidroCor = CardSkin.ownLook(SystemLook.GLASS_COLOR, "SERIES")
        assertEquals(CardSkin.OwnLook(SystemLook.GLASS.caixa, IconPalette.cor("series"), true, CardSkin.VIDRO_FIO), vidroCor)
        // itens diferentes ganham cores diferentes
        val tipos = listOf("TV", "SERIES", "FILMES", "RADIO", "PODCASTS", "JOGOS")
        assertEquals(tipos.size, tipos.map { CardSkin.ownLook(L, it).tinta }.toSet().size)
    }

    /** Os números de fábrica dos cards (eram as opções padrão das Fileiras). */
    @Test fun medidasDeFabrica() {
        assertEquals(128f, CardSkin.CARD_W); assertEquals(72f, CardSkin.CARD_H)
        assertEquals(8f, CardSkin.GAP); assertEquals(8f, CardSkin.CORNERS); assertEquals(1.3f, CardSkin.FOCUS_K)
    }
}
