package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.network.Dns.Modo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Volta ao DNS escolhido depois de uma queda (14/12/2026): a Sala ficou dias no Automático com o aviso "Cloudflare não
 * respondeu" e a porta 853 da Cloudflare aberta. Aqui a regra de quando tentar e a pergunta DoT montada à mão.
 */
class DnsVoltaTest {
    private val agora = 1_800_000_000_000L
    private fun tenta(caiu: String? = "security.cloudflare-dns.com", modo: Modo = Modo.AUTOMATICO, validado: Boolean = true,
                      pausa: Boolean = false, doAdGuard: Boolean = false, ultima: Long = 0L) =
        Dns.deveTentarVoltar(caiu, modo, validado, pausa, doAdGuard, agora, ultima)

    @Test fun tentaQuandoCaiuEAInternetEstaDePe() = assertTrue(tenta())
    @Test fun semMarcaNaoTenta() { assertFalse(tenta(caiu = null)); assertFalse(tenta(caiu = " ")) }
    @Test fun dnsTrocadoPorForaNaoTenta() { assertFalse(tenta(modo = Modo.HOST)); assertFalse(tenta(modo = Modo.DESLIGADO)) }
    @Test fun semInternetValidadaNaoTenta() = assertFalse(tenta(validado = false))
    @Test fun pausaDoAdGuardNaoTenta() { assertFalse(tenta(pausa = true)); assertFalse(tenta(doAdGuard = true)) }

    @Test fun esperaMeiaHoraEntreTentativas() {
        assertFalse(tenta(ultima = agora - 60_000L))
        assertFalse(tenta(ultima = agora - Dns.INTERVALO_VOLTA_MS + 1))
        assertTrue(tenta(ultima = agora - Dns.INTERVALO_VOLTA_MS))
        assertTrue("relógio que voltou não trava a tentativa", tenta(ultima = agora + 3_600_000L))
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
