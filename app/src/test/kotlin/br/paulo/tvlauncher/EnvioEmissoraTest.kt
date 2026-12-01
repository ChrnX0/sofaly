package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.EnvioEmissora
import br.paulo.tvlauncher.player.EnvioEmissora.Estado
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EnvioEmissoraTest {
    private fun envio(id: String = "br-tv-x", contato: String = "ti@emissora.com.br") = EnvioEmissora(
        id = id, nome = "TV X", pais = "BR", url = "https://tv.emissora.com.br/ao-vivo.m3u8",
        paginaOficial = "https://emissora.com.br/ao-vivo", contato = contato, recebidoEm = "2026-12-01")

    @Test fun pedidoCompletoNaoTemProblema() = assertNull(EnvioEmissora.problema(envio()))

    @Test fun pedidoIncompletoDizOMotivo() {
        assertEquals("contato sem e-mail", EnvioEmissora.problema(envio(contato = "ligue para mim")))
        assertEquals("sem id", EnvioEmissora.problema(envio(id = "")))
        assertEquals("endereço da transmissão deve ser http(s)", EnvioEmissora.problema(envio().copy(url = "rtmp://x")))
    }

    @Test fun pendenteNaoViraCanalAntesDeConferir() {
        assertNull(EnvioEmissora.paraCatalogo(envio()))
        assertNull(EnvioEmissora.paraCatalogo(EnvioEmissora.recusar(envio())))
    }

    @Test fun conferidoViraCanalComQuemEnviouEDataDaConferencia() {
        val c = EnvioEmissora.conferir(envio(), "2026-12-02")!!
        val canal = EnvioEmissora.paraCatalogo(c)!!
        assertEquals("br", canal.pais)
        assertEquals("ti@emissora.com.br", canal.enviadoPor)
        assertEquals("2026-12-02", canal.conferidoEm)
        assertEquals("https://emissora.com.br/ao-vivo", canal.fonte)
    }

    @Test fun conferirRecusaPedidoRuimOuJaDecidido() {
        assertNull(EnvioEmissora.conferir(envio(contato = "x"), "2026-12-02"))
        assertNull(EnvioEmissora.conferir(envio(), "ontem"))
        assertNull(EnvioEmissora.conferir(EnvioEmissora.conferir(envio(), "2026-12-02")!!, "2026-12-03"))
    }

    @Test fun jsonVaiEVolta() {
        val l = listOf(envio(), EnvioEmissora.conferir(envio("b"), "2026-12-02")!!)
        assertEquals(l, EnvioEmissora.deJson(EnvioEmissora.paraJson(l)))
        assertEquals(emptyList<EnvioEmissora>(), EnvioEmissora.deJson("lixo"))
        assertNotNull(EnvioEmissora.deJson("[{}]").firstOrNull())
    }
}
