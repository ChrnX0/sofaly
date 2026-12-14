package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.network.Dns.Modo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Volta ao DNS escolhido depois de uma queda (14/12/2026): a Sala ficou dias no Automático com o aviso "Cloudflare não
 * respondeu" e a porta 853 da Cloudflare aberta. Aqui a regra de quando tentar (espera crescente 1, 2, 5, 15, 30 min e a
 * tentativa forçada quando a rede valida) e a pergunta DoT montada à mão.
 */
class DnsVoltaTest {
    private val agora = 1_800_000_000_000L
    private val min = 60_000L
    private fun tenta(caiu: String? = "security.cloudflare-dns.com", noEstado: Boolean = true, validado: Boolean = true,
                      pausa: Boolean = false, doAdGuard: Boolean = false, feitas: Int = 0, ultima: Long = 0L,
                      forcar: Boolean = false) =
        DnsFallback.deveTentarVoltar(caiu, noEstado, validado, pausa, doAdGuard, feitas, agora, ultima, forcar)

    @Test fun tentaQuandoCaiuEAInternetEstaDePe() = assertTrue(tenta())
    @Test fun semMarcaNaoTenta() { assertFalse(tenta(caiu = null)); assertFalse(tenta(caiu = " ")) }
    @Test fun dnsTrocadoPorForaNaoTenta() = assertFalse(tenta(noEstado = false))
    @Test fun semInternetValidadaNaoTenta() { assertFalse(tenta(validado = false)); assertFalse(tenta(validado = false, forcar = true)) }
    @Test fun pausaDoAdGuardNaoTenta() { assertFalse(tenta(pausa = true)); assertFalse(tenta(doAdGuard = true, forcar = true)) }

    @Test fun esperaCresce1_2_5_15_30MinutosEDepoisFicaEm30() {
        assertEquals(listOf(1L, 2L, 5L, 15L, 30L, 30L, 30L).map { it * min }, (0..6).map { DnsFallback.espera(it) })
        listOf(1L, 2L, 5L, 15L, 30L, 30L).forEachIndexed { feitas, m ->
            assertFalse("tentativa ${feitas + 1} antes da hora", tenta(feitas = feitas, ultima = agora - m * min + 1))
            assertTrue("tentativa ${feitas + 1} na hora", tenta(feitas = feitas, ultima = agora - m * min))
        }
        assertEquals(30 * min - 10 * min, DnsFallback.faltaParaTentar(5, agora, agora - 10 * min))
    }

    @Test fun relogioQueVoltouNaoTravaATentativa() {
        assertTrue(tenta(feitas = 4, ultima = agora + 3_600_000L))
        assertEquals(0L, DnsFallback.faltaParaTentar(4, agora, agora + 3_600_000L))
    }

    @Test fun redeQueValidouAdiantaATentativaMasNoMaximoUmaPorMinuto() {
        assertFalse("sem forçar espera os 15 min", tenta(feitas = 3, ultima = agora - 2 * min))
        assertTrue("rede validou: tenta já", tenta(feitas = 3, ultima = agora - 2 * min, forcar = true))
        assertFalse("acabou de tentar (ou de trocar): não repete", tenta(feitas = 3, ultima = agora - 30_000L, forcar = true))
        assertTrue(tenta(feitas = 3, ultima = agora - min, forcar = true))
    }

    @Test fun perguntaDoTTemTamanhoNaFrenteENomeEmRotulos() {
        val p = DotProbe.pergunta(0xBEEF, "www.google.com")
        val corpo = p.copyOfRange(2, p.size)
        assertEquals(corpo.size, ((p[0].toInt() and 0xFF) shl 8) or (p[1].toInt() and 0xFF))
        assertEquals(0xBE, corpo[0].toInt() and 0xFF); assertEquals(0xEF, corpo[1].toInt() and 0xFF)
        assertEquals(0x01, corpo[2].toInt()); assertEquals(1, corpo[5].toInt())   // RD; 1 pergunta
        val nome = corpo.copyOfRange(12, corpo.size - 4)
        assertEquals(listOf(3, 'w'.code, 'w'.code, 'w'.code, 6), nome.take(5).map { it.toInt() })
        assertEquals(0, nome.last().toInt())
        assertEquals(listOf(0, 1, 0, 1), corpo.takeLast(4).map { it.toInt() })   // tipo A, classe IN
    }

    private fun resposta(id: Int, flags: Int, respostas: Int) = byteArrayOf(
        (id shr 8).toByte(), id.toByte(), (flags shr 8).toByte(), flags.toByte(), 0, 1, 0, respostas.toByte(), 0, 0, 0, 0)

    @Test fun respostaSoValeComMesmoIdNoerrorEEndereco() {
        assertTrue(DotProbe.respostaBoa(7, resposta(7, 0x8180, 1)))
        assertFalse("outro id", DotProbe.respostaBoa(7, resposta(8, 0x8180, 1)))
        assertFalse("não é resposta", DotProbe.respostaBoa(7, resposta(7, 0x0100, 1)))
        assertFalse("SERVFAIL", DotProbe.respostaBoa(7, resposta(7, 0x8182, 0)))
        assertFalse("REFUSED com endereço", DotProbe.respostaBoa(7, resposta(7, 0x8185, 1)))
        assertFalse("sem endereço", DotProbe.respostaBoa(7, resposta(7, 0x8180, 0)))
        assertFalse("curta", DotProbe.respostaBoa(7, ByteArray(5)))
    }
}
