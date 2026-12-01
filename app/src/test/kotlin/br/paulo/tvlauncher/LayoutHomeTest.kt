package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.IconeCruz
import br.paulo.tvlauncher.home.LayoutHome
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutHomeTest {
    @Test fun iconesDaCruzTemPadraoEValorEstranhoVoltaAoPadrao() {
        assertEquals(IconeCruz.Estilo.OBJETO, LayoutHome.iconesCruz(0))
        assertEquals(IconeCruz.Estilo.SIMBOLO, LayoutHome.iconesCruz(1))   // o 1 já gravado antes do Duotom continua Símbolo
        assertEquals(IconeCruz.Estilo.DUOTOM, LayoutHome.iconesCruz(2))
        assertEquals(IconeCruz.Estilo.LINHA, LayoutHome.iconesCruz(3))     // 18/11/2026: Linha entrou no fim
        assertEquals(IconeCruz.Estilo.AZULEJO, LayoutHome.iconesCruz(-1))  // valor estranho: o padrão (Azulejo, 23/11/2026)
        assertEquals(IconeCruz.Estilo.AZULEJO, LayoutHome.iconesCruz(8))   // Azulejo entrou no fim
    }
}
