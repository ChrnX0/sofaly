package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Escolher de novo no painel um servidor de internet (DNS) já salvo não troca o nome que ele tem (24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PanelDnsNameTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun nomes() = Dns.salvos(app).map { it.nome to it.host }

    @Test fun reescolherMantemONome() {
        Dns.salvarEscolhido(app, "dns.exemplo.com", " Casa ")
        Dns.salvarEscolhido(app, "dns.exemplo.com", "")
        assertEquals(listOf("Casa" to "dns.exemplo.com"), nomes())
    }

    @Test fun nomeNovoTrocaENovoSemNomeUsaOEndereco() {
        Dns.salvarEscolhido(app, "dns.exemplo.com", "Casa")
        Dns.salvarEscolhido(app, "dns.exemplo.com", "Trabalho")
        Dns.salvarEscolhido(app, "outro.exemplo.com", "")
        assertEquals(setOf("Trabalho" to "dns.exemplo.com", "outro" to "outro.exemplo.com"), nomes().toSet())
    }

    /** A rota do painel usa essa regra (o app manda o endereço sem nome ao tocar num servidor da lista). */
    @Test fun aRotaDoPainelUsaARegra() {
        assertTrue("Dns.salvarEscolhido(app, host, o.optText(\"nome\"))" in CodeSource.file("PanelDns.kt").readText())
    }
}
