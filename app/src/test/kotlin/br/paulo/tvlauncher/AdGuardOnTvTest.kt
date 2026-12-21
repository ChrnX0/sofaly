package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.AdGuardDns
import br.paulo.tvlauncher.settings.AdGuardOnTv
import br.paulo.tvlauncher.settings.AdGuardOnTv.Acao
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A conta AdGuard configurada na TV: o que aparece em cada situação (as mesmas condições do painel, app.js desenharAdGuard). */
class AdGuardOnTvTest {
    private val familia = AdGuardOnTv.Familia(ligada = false, youtube = true, busca = true, adulto = true, servicos = emptySet())
    private fun acoes(chave: String? = "…1234", ligada: Boolean = false, dns: Boolean = false, pausa: Long? = null) =
        AdGuardOnTv.acoes(AdGuardOnTv.Estado(chave, ligada, dns, pausa, familia, familiaFalhou = false))

    @Test fun semChaveSoPedeAChave() = assertEquals(listOf(Acao.CHAVE), acoes(chave = null))

    @Test fun comChaveOPrimeiroPassoELigar() = assertEquals(listOf(Acao.LIGAR, Acao.CHAVE, Acao.DESLIGAR), acoes())

    @Test fun ligadaMostraPaisEPausa() =
        assertEquals(listOf(Acao.PAIS, Acao.PAUSAR, Acao.DIA, Acao.CHAVE, Acao.DESLIGAR), acoes(ligada = true, dns = true))

    @Test fun pausadaSoOfereceVoltarABloquear() {
        val a = acoes(ligada = true, dns = false, pausa = 1L)
        assertEquals(Acao.RETOMAR, a.first())
        assertFalse(Acao.LIGAR in a)
        assertFalse(Acao.PAUSAR in a)
    }

    @Test fun ligadaMasComOutroDnsOfereceLigarDeNovo() {
        val a = acoes(ligada = true, dns = false)
        assertEquals(Acao.LIGAR, a.first())
        assertTrue(Acao.PAIS in a)
        assertFalse(Acao.PAUSAR in a)
    }

    @Test fun servicosBloqueadosVemPrimeiro() {
        val todos = listOf("z" to "Zoom", "a" to "amazon", "t" to "TikTok", "b" to "Bluesky").map { AdGuardDns.Servico(it.first, it.second) }
        assertEquals(listOf("t", "a", "b", "z"), AdGuardOnTv.ordenar(todos, setOf("t")).map { it.id })
    }

    @Test fun okMarcaEDesmarca() {
        assertEquals(setOf("t"), AdGuardOnTv.alternar(emptySet(), "t"))
        assertEquals(emptySet<String>(), AdGuardOnTv.alternar(setOf("t"), "t"))
    }

    @Test fun todoErroTemUmTextoProprio() =
        assertEquals(AdGuardDns.Erro.values().size, AdGuardDns.Erro.values().map { AdGuardOnTv.textoErro(it) }.toSet().size)
}
