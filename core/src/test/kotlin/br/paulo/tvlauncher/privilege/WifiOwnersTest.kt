package br.paulo.tvlauncher.privilege

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiOwnersTest {
    /** O formato visto na Sala em 01/12/2026: a rede da casa criada pelo assistente da 1ª configuração. */
    @Test fun leDonosDaSaidaReal() {
        val saida = "cname=com.google.android.tungsten.setupwraith\ncname=com.google.android.tungsten.setupwraith\n" +
            "cname=android.uid.system:1000\ncname=com.vendor.wifi_helper\n"
        assertEquals(setOf("com.google.android.tungsten.setupwraith", "com.vendor.wifi_helper"), WifiOwners.parse(saida))
    }

    @Test fun vazioOuSemShell() {
        assertTrue(WifiOwners.parse(null).isEmpty())
        assertTrue(WifiOwners.parse("").isEmpty())
        assertTrue(WifiOwners.parse("Permission Denial: can't dump").isEmpty())
    }

    @Test fun donoNaoCongelaSemLeituraVaiComoAntes() {
        val donos = setOf("com.vendor.wifi_helper")
        assertFalse(WifiOwners.podeCongelar("com.vendor.wifi_helper", donos))
        assertTrue(WifiOwners.podeCongelar("com.tcl.bi", donos))
        assertTrue(WifiOwners.podeCongelar("com.vendor.wifi_helper", null))
    }

    /** Revisão do #773: sem nenhuma leitura (TV com dono e sem shell), o dono da rede da casa segue travado. */
    @Test fun setupwraithTravadoMesmoSemLeitura() {
        assertFalse(WifiOwners.podeCongelar("com.google.android.tungsten.setupwraith", null))
        assertFalse(WifiOwners.podeCongelar("com.google.android.apps.tv.setupwraith", emptySet()))
    }

    /** Revisão do #773: leitura vazia ou cortada pelo tempo não vale; leitura boa nunca encolhe o que se sabia. */
    @Test fun leituraRuimNaoApagaOsDonosConhecidos() {
        val antigos = setOf("com.vendor.wifi_helper")
        assertEquals(null, WifiOwners.leitura(null, antigos))
        assertEquals(null, WifiOwners.leitura("", antigos))
        assertEquals(null, WifiOwners.leitura("[saída cortada: o comando passou de 20 s]\ncname=com.x.y", antigos))
        assertEquals(antigos, WifiOwners.leitura("Can't find service: wifi", antigos))
        assertEquals(setOf("com.vendor.wifi_helper", "com.novo.dono"), WifiOwners.leitura("cname=com.novo.dono\n", antigos))
        assertEquals(setOf("com.novo.dono"), WifiOwners.leitura("cname=com.novo.dono", null))
    }

    @Test fun pausaEntreLotesNuncaNoFim() {
        assertEquals(listOf(0L, 0L, 0L, 20_000L, 0L, 0L, 0L, 20_000L, 0L), (1..9).map { WifiOwners.pausaApos(it, 9) })
        assertEquals(0L, WifiOwners.pausaApos(4, 4))
        assertEquals(0L, WifiOwners.pausaApos(0, 4))
    }
}
