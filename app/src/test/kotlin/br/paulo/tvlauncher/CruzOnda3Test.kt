package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.LocalProfiles
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.home.CruzOnda3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CruzOnda3Test {
    @Test fun ambienteSoComACruzParadaEmFocoESemNadaTocando() {
        assertTrue(CruzOnda3.entraAmbiente(true, cruzEmFoco = true, todosAbertos = false, menuAberto = false, tocando = false))
        assertFalse("desligado", CruzOnda3.entraAmbiente(false, true, false, false, false))
        assertFalse("foco na barra de cima", CruzOnda3.entraAmbiente(true, false, false, false, false))
        assertFalse("todos os apps", CruzOnda3.entraAmbiente(true, true, true, false, false))
        assertFalse("menu aberto", CruzOnda3.entraAmbiente(true, true, false, true, false))
        assertFalse("rádio tocando", CruzOnda3.entraAmbiente(true, true, false, false, true))
    }

    @Test fun arteVaiParaOLadoOpostoDaTecla() {
        assertEquals(1 to 0, CruzOnda3.paralaxe(CruzLogica.Tecla.ESQUERDA))
        assertEquals(-1 to 0, CruzOnda3.paralaxe(CruzLogica.Tecla.DIREITA))
        assertEquals(0 to 1, CruzOnda3.paralaxe(CruzLogica.Tecla.CIMA))
        assertEquals(0 to -1, CruzOnda3.paralaxe(CruzLogica.Tecla.BAIXO))
        assertEquals(0 to 0, CruzOnda3.paralaxe(CruzLogica.Tecla.OK))
    }

    @Test fun quemEstaVendoSoComDoisPerfisDepoisDeDormir() {
        val hora = 60 * 60_000L
        assertTrue(CruzOnda3.perguntaQuemVe(true, contas = 2, dormiuMs = 8 * hora, desdeQueLigouMs = 3000, visita = false))
        assertFalse("um perfil só", CruzOnda3.perguntaQuemVe(true, 1, 8 * hora, 3000, false))
        assertFalse("cochilo de 10 min", CruzOnda3.perguntaQuemVe(true, 2, 10 * 60_000L, 3000, false))
        assertFalse("HOME muito depois de ligar", CruzOnda3.perguntaQuemVe(true, 2, 8 * hora, 10 * 60_000L, false))
        assertFalse("modo visita", CruzOnda3.perguntaQuemVe(true, 2, 8 * hora, 3000, true))
        assertFalse("desligado", CruzOnda3.perguntaQuemVe(false, 3, 8 * hora, 3000, false))
    }

    /** Perfis locais (01/12/2026): 1 conta Google + 1 pessoa sem conta já são dois perfis, a pergunta aparece. */
    @Test fun quemEstaVendoContaOsPerfisLocais() {
        val hora = 60 * 60_000L
        val perfis = LocalProfiles.merge(listOf("ana@gmail.com"), listOf("p-bia-x7k2"))
        assertEquals(2, perfis.size)
        assertTrue(CruzOnda3.perguntaQuemVe(true, perfis.size, 8 * hora, 3000, false))
        assertFalse("só a conta Google", CruzOnda3.perguntaQuemVe(true, listOf("ana@gmail.com").size, 8 * hora, 3000, false))
    }


    @Test fun ociosoDepoisDoTempoEscolhido() {
        assertEquals(2 * 60_000L, CruzOnda3.ambienteMs(1))      // padrão de fábrica: 2 min (o de antes)
        assertEquals(30 * 60_000L, CruzOnda3.ambienteMs(4))
        assertEquals(2 * 60_000L, CruzOnda3.ambienteMs(99))     // índice estranho = padrão
    }

    @Test fun esperaDoAbrirAoLigar() {
        assertEquals(1000L, br.paulo.tvlauncher.home.CardMenu.delayMs(0))
        assertEquals(20_000L, br.paulo.tvlauncher.home.CardMenu.delayMs(4))
        assertEquals(1000L, br.paulo.tvlauncher.home.CardMenu.delayMs(-1))
    }

    @Test fun voltarDuasVezes() {
        assertTrue(CruzOnda3.voltarDuplo(1000, 1400))
        assertFalse(CruzOnda3.voltarDuplo(1000, 1700))   // devagar demais: são dois Voltar soltos
        assertFalse(CruzOnda3.voltarDuplo(0, 300))       // o 1º Voltar
    }
}
