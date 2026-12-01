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

    @Test fun valorDaSofyForaDaListaVaiAoMaisProximo() {
        assertEquals(40, NightVolume.proximo(33, 1))   // 33 fica perto de 30; o próximo é 40
        assertEquals(20, NightVolume.proximo(33, -1))
    }
}
