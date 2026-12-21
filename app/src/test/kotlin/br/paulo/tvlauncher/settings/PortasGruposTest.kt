package br.paulo.tvlauncher.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Grupos das portas (10/12/2026, espelho do painel web): "Dia a dia" = portas 0..4, "Sistema e avançado" = porta 5. */
class PortasGruposTest {
    @Test fun sistemaEhASexta() = assertEquals(PortasConfig.PORTAS.size - 1, PortasConfig.PRIMEIRA_DO_SISTEMA)

    @Test fun casaERemotoFicamNoMesmoGrupo() {
        // O painel põe Acesso remoto no "Dia a dia": a porta "Casa e rede" (abas 4 e 5) não pode ser cortada ao meio.
        assertTrue(PortasConfig.daAba(4) == PortasConfig.daAba(5) && PortasConfig.daAba(5) < PortasConfig.PRIMEIRA_DO_SISTEMA)
    }

    @Test fun tituloSoComOsDoisGrupos() {
        assertTrue(PortasConfig.doisGrupos(listOf(0, 1, 2, 3, 4, 5)))
        assertFalse(PortasConfig.doisGrupos(listOf(0, 1, 2, 3, 4)))   // Simples sem a porta do sistema
        assertFalse(PortasConfig.doisGrupos(listOf(5)))
    }
}
