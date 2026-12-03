package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.player.PlayerIsland
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerIslandTest {
    /** No player, o que toca é o próprio vídeo: a ilha de lá não repete o "tocando agora", mas guarda o resto da fila. */
    @Test fun semOTocandoAgora() {
        val e = BarraIlha.Estado(
            campainha = "Campainha · 22:38", campainhaHaMs = 30_000L,
            tocandoTitulo = "Hey Jude · The Beatles", tocando = true,
            jogo = "Jogo · Brasil x Argentina 21:00",
        )
        val fila = PlayerIsland.filaDoPlayer(e)
        assertEquals(listOf(BarraIlha.Tipo.CAMPAINHA, BarraIlha.Tipo.JOGO), fila.map { it.tipo })
        assertEquals(BarraIlha.fila(e).filterNot { it.tipo == BarraIlha.Tipo.TOCANDO }, fila)
    }

    @Test fun filaVaziaDeixaSoAHora() {
        assertEquals(emptyList<BarraIlha.Evento>(), PlayerIsland.filaDoPlayer(BarraIlha.Estado(tocandoTitulo = "Filme", tocando = true)))
    }
}
