package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.PlayerDados
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #1595: a TV ao vivo a frio só dispensa a conta sem lista guardada quando outra conta já tem canais para mostrar. */
class AberturaFrioTest {
    @Test fun umaContaSemCacheBaixaNaFrenteEMostraCarregando() {
        assertFalse(PlayerDados.abreSoComCache(aceitarVencida = true, forcar = false, contaTemCache = listOf(false)))
    }

    @Test fun primeiroUsoSemNenhumaListaBaixaNaFrente() {
        assertFalse(PlayerDados.abreSoComCache(true, false, listOf(false, false)))
        assertFalse(PlayerDados.abreSoComCache(true, false, emptyList()))
    }

    @Test fun contaComCacheAbreNaHoraEAOutraEntraDepois() {
        assertTrue(PlayerDados.abreSoComCache(true, false, listOf(false, true)))
        assertTrue(PlayerDados.abreSoComCache(true, false, listOf(true, true)))
    }

    @Test fun atualizacaoEForcadoSempreBaixam() {
        assertFalse(PlayerDados.abreSoComCache(aceitarVencida = false, forcar = false, contaTemCache = listOf(true, false)))
        assertFalse(PlayerDados.abreSoComCache(aceitarVencida = true, forcar = true, contaTemCache = listOf(true, false)))
    }
}
