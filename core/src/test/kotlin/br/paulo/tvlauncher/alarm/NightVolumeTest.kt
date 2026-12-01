package br.paulo.tvlauncher.alarm

import org.junit.Assert.assertEquals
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
}
