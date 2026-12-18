package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.Recado
import br.paulo.tvlauncher.player.M3u
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Caça a defeitos (17/12/2026): controle/tab em URL de M3U e CR solto em Recado. */
class M3uRecadoCacaTest {
    @Test fun m3uUrlAceitaRecusaTabQuebraEControle() {
        assertTrue(M3u.urlAceita("https://srv.example/canal.m3u8"))
        assertFalse(M3u.urlAceita("https://srv.example/canal\t.m3u8"))
        assertFalse(M3u.urlAceita("https://srv.example/canal\n.m3u8"))
        assertFalse(M3u.urlAceita("https://srv.example/canal\u0000.m3u8"))
    }

    @Test fun recadoComCrSoltoQuebraLinhaSemColarPalavras() {
        assertEquals("Linha 1\nLinha 2", Recado.limpar("Linha 1\rLinha 2"))
        assertEquals("Linha 1\nLinha 2", Recado.limpar("Linha 1\r\nLinha 2"))
    }
}
