package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.network.Dns.Modo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rede de segurança do DNS escolhido (14/12/2026, refeita): histerese (3 falhas em 2 min, nunca uma só) e reserva
 * protegido (Quad9, ou Cloudflare com filtro de malware quando o escolhido é o Quad9) antes do Automático.
 */
class DnsFallbackTest {
    private val t0 = 1_800_000_000_000L
    private val s = 1_000L

    private fun registrarTodas(vararg em: Long): List<Long> =
        em.fold(emptyList()) { lista, agora -> DnsFallback.registrar(lista, agora) }

    @Test fun umaQuedaSoNaoTroca() {
        val l = registrarTodas(t0)
        assertFalse(DnsFallback.deveTrocar(l, t0))
    }

    @Test fun duasQuedasAindaNaoTrocam() = assertFalse(DnsFallback.deveTrocar(registrarTodas(t0, t0 + 40 * s), t0 + 40 * s))

    @Test fun tresQuedasEmDoisMinutosTrocam() {
        val l = registrarTodas(t0, t0 + 40 * s, t0 + 80 * s)
        assertEquals(3, l.size)
        assertTrue(DnsFallback.deveTrocar(l, t0 + 80 * s))
    }

    @Test fun quedasEspalhadasNaoSomam() {
        // 3 quedas, mas a 1ª ficou fora da janela de 2 min quando veio a 3ª.
        val l = registrarTodas(t0, t0 + 70 * s, t0 + 140 * s)
        assertFalse(DnsFallback.deveTrocar(l, t0 + 140 * s))
        assertEquals(2, DnsFallback.recentes(l, t0 + 140 * s).size)
    }

    @Test fun falhasColadasContamUmaVez() {
        // HOME retomada, guardião e rede conferindo no mesmo instante = a mesma queda.
        val l = registrarTodas(t0, t0 + 2 * s, t0 + 5 * s, t0 + 19 * s)
        assertEquals(listOf(t0), l)
        assertFalse(DnsFallback.deveTrocar(l, t0 + 19 * s))
        assertEquals(2, DnsFallback.registrar(l, t0 + 20 * s).size)
    }

    @Test fun relogioQueVoltouNaoConta() {
        // Marca 1 h no futuro (relógio voltou depois): não é falha recente.
        val l = DnsFallback.registrar(listOf(t0 + 3_600_000L, t0 + 3_640_000L), t0)
        assertEquals(listOf(t0), l)
        assertFalse(DnsFallback.deveTrocar(l, t0))
    }

    @Test fun reservaEhOutroDnsProtegido() {
        assertEquals("dns.quad9.net", DnsFallback.reserva("security.cloudflare-dns.com"))
        assertEquals("dns.quad9.net", DnsFallback.reserva("abc123.d.adguard-dns.com"))
        assertEquals("dns.quad9.net", DnsFallback.reserva("meu.dns.exemplo"))
        assertEquals("security.cloudflare-dns.com", DnsFallback.reserva("DNS.Quad9.net"))
    }

    @Test fun reservasTemEnderecoFixoENaoDependemDeDns() {
        assertArrayEquals(byteArrayOf(9, 9, 9, 9), DnsFallback.enderecos("dns.quad9.net")[0])
        assertArrayEquals(byteArrayOf(149.toByte(), 112, 112, 112), DnsFallback.enderecos("dns.quad9.net")[1])
        assertArrayEquals(byteArrayOf(1, 1, 1, 2), DnsFallback.enderecos("security.cloudflare-dns.com")[0])
        assertArrayEquals(byteArrayOf(1, 0, 0, 2), DnsFallback.enderecos("security.cloudflare-dns.com")[1])
        assertTrue(DnsFallback.enderecos("meu.dns.exemplo").isEmpty())
        // Todo reserva possível tem endereço fixo.
        listOf("security.cloudflare-dns.com", "dns.quad9.net", "x.y").forEach {
            assertEquals(2, DnsFallback.enderecos(DnsFallback.reserva(it)).size)
        }
    }

    @Test fun reservaEstaNaListaDeDnsComFiltroDeMalware() {
        val protegidos = Dns.PRESETS.filter { it.nota != 0 }.map { it.host.lowercase() }
        assertTrue(protegidos.contains(DnsFallback.QUAD9))
        assertTrue(protegidos.contains(DnsFallback.CLOUDFLARE_SEGURO))
    }

    @Test fun estadoDaQuedaSegueOReservaOuOAutomatico() {
        assertTrue(DnsFallback.noEstadoDaQueda(Modo.AUTOMATICO, null, null))
        assertFalse(DnsFallback.noEstadoDaQueda(Modo.HOST, "dns.quad9.net", null))
        assertTrue(DnsFallback.noEstadoDaQueda(Modo.HOST, "DNS.QUAD9.NET", "dns.quad9.net"))
        assertFalse("pessoa escolheu outro DNS", DnsFallback.noEstadoDaQueda(Modo.HOST, "x.y", "dns.quad9.net"))
        assertFalse(DnsFallback.noEstadoDaQueda(Modo.AUTOMATICO, null, "dns.quad9.net"))
        assertFalse(DnsFallback.noEstadoDaQueda(Modo.DESLIGADO, null, null))
    }
}
