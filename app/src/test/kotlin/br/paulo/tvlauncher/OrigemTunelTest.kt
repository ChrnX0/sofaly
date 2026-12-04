package br.paulo.tvlauncher

import br.paulo.tvlauncher.panel.ErroHttp
import br.paulo.tvlauncher.panel.OrigemTunel
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** A origem do túnel Tailscale (04/12/2026): o PIN passa a ser contado por aparelho, e só o túnel (a própria TV) pode informar a origem. */
class OrigemTunelTest {
    private fun entrada(s: String) = BufferedInputStream(ByteArrayInputStream(s.toByteArray(Charsets.ISO_8859_1)))

    @Test fun pedidoComumNaoEMexidoENaoConsomeNada() {
        val e = entrada("GET / HTTP/1.1\r\nHost: tv\r\n\r\n")
        assertNull(OrigemTunel.ler(e, daTv = true))
        assertNull(OrigemTunel.ler(e, daTv = false))
        assertEquals("GET / HTTP/1.1", e.bufferedReader().readLine())
    }

    @Test fun linhaDoTunelDaTvDaAOrigemEDeixaOPedidoIntacto() {
        val e = entrada("PROXY TCP4 100.101.102.103 192.168.1.50 51234 8080\r\nGET /x HTTP/1.1\r\n\r\n")
        assertEquals("100.101.102.103", OrigemTunel.ler(e, daTv = true))
        assertEquals("GET /x HTTP/1.1", e.bufferedReader().readLine())
    }

    @Test fun ipv6DoTailscale() {
        val e = entrada("PROXY TCP6 FD7A:115C:A1E0::1 192.168.1.50 1 8080\r\nGET / HTTP/1.1\r\n")
        assertEquals("fd7a:115c:a1e0::1", OrigemTunel.ler(e, daTv = true))
    }

    @Test fun quemNaoEATvNaoPodeFingirOrigem() {
        // Um aparelho da rede de casa mandando a linha para fugir do bloqueio de PIN: recusado, não ignorado.
        val e = entrada("PROXY TCP4 1.2.3.4 192.168.1.50 1 8080\r\nGET / HTTP/1.1\r\n\r\n")
        assertEquals(400, assertThrows(ErroHttp::class.java) { OrigemTunel.ler(e, daTv = false) }.codigo)
    }

    @Test fun linhaMalformadaOuComNomeEmVezDeIpERecusada() {
        for (l in listOf("PROXY TCP4 nome.exemplo 192.168.1.50 1 8080", "PROXY TCP4 999.1.1.1 192.168.1.50 1 8080",
            "PROXY UNKNOWN", "PROXY TCP4 1.2.3.4", "PROXY TCP6 1.2.3.4 192.168.1.50 1 8080", "PROXY TCP4 1.2.3.4 x y z w")) {
            assertEquals(l, 400, assertThrows(ErroHttp::class.java) { OrigemTunel.ler(entrada("$l\r\nGET / HTTP/1.1\r\n\r\n"), daTv = true) }.codigo)
        }
    }

    @Test fun linhaSemFimNaoSegura() {
        assertThrows(ErroHttp::class.java) { OrigemTunel.ler(entrada("PROXY TCP4 " + "1".repeat(300)), daTv = true) }
        assertThrows(ErroHttp::class.java) { OrigemTunel.ler(entrada("PROXY TCP4 1.2.3.4"), daTv = true) }
    }

    @Test fun conexaoCurtaDemaisNaoQuebra() {
        assertNull(OrigemTunel.ler(entrada("GE"), daTv = true))
        assertNull(OrigemTunel.ler(entrada(""), daTv = true))
    }
}
