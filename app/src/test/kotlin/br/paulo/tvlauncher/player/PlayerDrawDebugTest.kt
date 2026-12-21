package br.paulo.tvlauncher.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** O A/B da rolagem de Filmes e Séries (PlayerDrawDebug): o texto do comando vira só reduções conhecidas. */
class PlayerDrawDebugTest {
    @Test fun leSoAsConhecidas() {
        assertEquals(setOf("capa_na_placa"), PlayerDrawDebug.ler("capa_na_placa"))
        assertEquals(setOf("capa_na_placa", "capa_sem_recorte"), PlayerDrawDebug.ler(" Capa_sem_recorte , capa_na_placa,xyz"))
        assertEquals(listOf("xyz"), PlayerDrawDebug.desconhecidas("capa_sem_recorte,xyz"))
        assertEquals(setOf("capa_recorte_antigo"), PlayerDrawDebug.ler("capa_recorte_antigo"))
        assertEquals(setOf("capa_pincel"), PlayerDrawDebug.ler("capa_pincel"))
        assertEquals(listOf("capa_assada"), PlayerDrawDebug.desconhecidas("capa_assada"))
    }

    @Test fun vazioENenhumaDesligamTudo() {
        assertTrue(PlayerDrawDebug.ler(null).isEmpty())
        assertTrue(PlayerDrawDebug.ler("").isEmpty())
        assertTrue(PlayerDrawDebug.ler("nenhuma").isEmpty())
        assertTrue(PlayerDrawDebug.desconhecidas("nenhuma").isEmpty())
    }

    @Test fun desligadoPorPadrao() {
        // Sem ter lido arquivo nenhum, o processo desenha do jeito normal.
        assertTrue(PlayerDrawDebug.reducoes.isEmpty())
        assertTrue(PlayerDrawDebug.capaAssada)
    }

    @Test fun capaAssadaSaiSoComChaveDeCantos() {
        assertTrue(PlayerDrawDebug.assadaCom(setOf("capa_na_placa")))
        for (k in listOf("capa_pincel", "capa_recorte_antigo", "capa_sem_recorte"))
            assertEquals(k, false, PlayerDrawDebug.assadaCom(setOf(k)))
    }
}
