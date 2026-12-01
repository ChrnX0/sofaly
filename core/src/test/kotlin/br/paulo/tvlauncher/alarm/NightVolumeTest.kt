package br.paulo.tvlauncher.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightVolumeTest {
    @Test fun sobeDesceEDaAVolta() {
        assertEquals(20, NightVolume.proximo(0, 1))
        assertEquals(0, NightVolume.proximo(20, -1))
        assertEquals(80, NightVolume.proximo(0, -1))   // desligado, seta para a esquerda = o maior
        assertEquals(0, NightVolume.proximo(80, 1))    // o maior, mais um = desligado
    }

    /** A Sofy grava 25, 35, 45...: a seta vai ao degrau vizinho na direção pedida, nunca pula nem desliga (revisão do #778). */
    @Test fun valorDaSofyForaDaListaVaiAoVizinhoNaDirecao() {
        assertEquals(20, NightVolume.proximo(25, -1))
        assertEquals(30, NightVolume.proximo(25, 1))
        assertEquals(30, NightVolume.proximo(35, -1))
        assertEquals(40, NightVolume.proximo(35, 1))
        assertEquals(50, NightVolume.proximo(55, -1))
        assertEquals(0, NightVolume.proximo(85, 1))    // acima do maior: sobe = dá a volta
        assertEquals(80, NightVolume.proximo(85, -1))
        assertEquals(0, NightVolume.proximo(10, -1))   // abaixo do menor teto: desce = desligado
    }

    @Test fun naNoiteSegueONoiteDaCasaComVolta() {
        val i = 23 * 60; val f = 7 * 60                       // 23:00–07:00, a da Sala
        assertTrue(NightVolume.naNoite(23 * 60, i, f))
        assertTrue(NightVolume.naNoite(6 * 60 + 30, i, f))     // 06:30: antes (fixo 23-6) ficava fora
        assertFalse(NightVolume.naNoite(7 * 60, i, f))
        assertFalse(NightVolume.naNoite(22 * 60 + 59, i, f))
        assertTrue(NightVolume.naNoite(60, 0, 6 * 60))         // noite sem volta
        assertFalse(NightVolume.naNoite(6 * 60, 0, 6 * 60))
        assertFalse(NightVolume.naNoite(100, 300, 300))        // início = fim: nunca
        assertEquals("23:00–07:00", NightVolume.faixa(i, f))
    }
}
