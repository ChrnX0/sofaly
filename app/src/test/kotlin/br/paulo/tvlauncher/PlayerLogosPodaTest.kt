package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.PlayerLogos
import org.junit.Assert.assertEquals
import org.junit.Test

/** Caça 02/12/2026 (disco cheio): o cache de logos e pôsteres tem teto; sai primeiro o que não é aberto há mais tempo. */
class PlayerLogosPodaTest {
    @Test fun cabeNoTetoNaoApagaNada() {
        assertEquals(emptyList<Int>(), PlayerLogos.aApagar(listOf(10L to 1L, 20L to 2L), 30))
        assertEquals(emptyList<Int>(), PlayerLogos.aApagar(emptyList(), 0))
    }

    @Test fun apagaDoUsoMaisAntigoAteCaber() {
        // tamanho to último uso
        val itens = listOf(40L to 300L, 40L to 100L, 40L to 200L, 40L to 400L)
        assertEquals(listOf(1, 2), PlayerLogos.aApagar(itens, 80))
        assertEquals(listOf(1, 2, 0, 3), PlayerLogos.aApagar(itens, 0))
    }
}
