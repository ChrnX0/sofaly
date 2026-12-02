package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.PlayerSeekThumb
import org.junit.Assert.assertEquals
import org.junit.Test

/** Caça 02/12/2026 (ângulo idiomas): a miniatura da busca segue o ponto da barra também em árabe (barra espelhada). */
class PlayerSeekThumbTest {
    // barra de progresso de 100 a 900 px; o quadro da barra de 80 a 920; miniatura de 160 px
    private fun x(at: Long, rtl: Boolean) = PlayerSeekThumb.left(100, 800, at, 1000, 160, 80, 840, rtl)

    @Test fun meioFicaNoMeioNasDuasDirecoes() {
        assertEquals(420, x(500, false))
        assertEquals(420, x(500, true))
    }

    @Test fun rtlEspelhaOPonto() {
        assertEquals(100 + 200 - 80, x(250, false))   // 1/4 do vídeo: perto da esquerda
        assertEquals(100 + 600 - 80, x(250, true))    // em árabe: perto da direita
    }

    @Test fun nuncaSaiDoQuadro() {
        assertEquals(80, x(0, false))          // começo: encosta na borda esquerda do quadro
        assertEquals(920 - 160, x(0, true))    // começo em árabe: encosta na direita
        assertEquals(920 - 160, x(1000, false))
        assertEquals(80, x(5000, true))        // alvo além do fim
    }

    @Test fun semMedidaNaoQuebra() {
        assertEquals(80, PlayerSeekThumb.left(100, 0, 10, 1000, 160, 80, 840, false))
        assertEquals(80, PlayerSeekThumb.left(100, 800, 10, 0, 160, 80, 840, true))
    }
}
