package br.paulo.tvlauncher

import br.paulo.tvlauncher.cast.CastRelay
import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Salto do repasse do Cast pelo IP que o nome resolveu (nip.io, DNS do atacante, rebinding). Endereços inventados. */
class CastEnderecoTest {
    private fun ip(s: String) = InetAddress.getByName(s)
    private val publica = "http://lista.exemplo/canal.m3u8"
    private val deCasa = "http://192.168.1.50:32400/video"

    @Test fun listaPublicaNaoAlcancaARedeDeCasaPeloNome() {
        for (a in listOf("192.168.1.1", "10.0.0.5", "172.16.0.9", "172.31.255.1", "100.64.0.1", "fd00::1", "fc00::2"))
            assertFalse("$a vindo de lista pública", CastRelay.allowedAddress(publica, ip(a)))
    }

    @Test fun nuncaLoopbackLinkLocalNemEsteAparelho() {
        for (from in listOf(publica, deCasa))
            for (a in listOf("127.0.0.1", "127.1.2.3", "::1", "169.254.1.1", "fe80::1", "0.0.0.0", "224.0.0.1"))
                assertFalse("$a vindo de $from", CastRelay.allowedAddress(from, ip(a)))
    }

    @Test fun servidorDeCasaPodeApontarParaOutroDeCasa() {
        assertTrue(CastRelay.allowedAddress(deCasa, ip("192.168.1.60")))
        assertTrue(CastRelay.allowedAddress("http://plex.lan:32400/", ip("10.0.0.7")))
    }

    @Test fun enderecoPublicoPassaDeQualquerOrigem() {
        assertTrue(CastRelay.allowedAddress(publica, ip("8.8.8.8")))
        assertTrue(CastRelay.allowedAddress(deCasa, ip("2001:db8::1")))
        assertTrue(CastRelay.allowedAddress(publica, ip("100.63.255.255")))   // logo abaixo do CGNAT
    }
}
