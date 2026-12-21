package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.player.LojaCurada
import br.paulo.tvlauncher.screensaver.PluginCatalog
import br.paulo.tvlauncher.settings.PresenceOnTv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O que era só do painel e agora se faz na TV (21/12/2026): presença, PC, Tela fácil e loja. As partes puras. */
class RestOnTvTest {
    @Test fun celularEscolhidoForaDaRedeContinuaNaListaParaTirar() {
        val vistos = listOf("aa:aa:aa:aa:aa:aa" to "Celular A", "bb:bb:bb:bb:bb:bb" to "Celular B", "aa:aa:aa:aa:aa:aa" to "Repetido")
        assertEquals(listOf("cc:cc:cc:cc:cc:cc" to "cc:cc:cc:cc:cc:cc", "aa:aa:aa:aa:aa:aa" to "Celular A", "bb:bb:bb:bb:bb:bb" to "Celular B"),
            PresenceOnTv.linhas(setOf("bb:bb:bb:bb:bb:bb", "cc:cc:cc:cc:cc:cc"), vistos))
        // Fonte muda (roteador sem resposta): sobram os escolhidos.
        assertEquals(listOf("person.a" to "person.a"), PresenceOnTv.linhas(listOf("person.a"), emptyList()))
        assertTrue(PresenceOnTv.linhas(emptyList(), emptyList()).isEmpty())
    }

    @Test fun homeAssistantSoMostraPessoasEAparelhosRastreados() {
        val estados = """[
            {"entity_id":"light.sala","state":"on","attributes":{"friendly_name":"Luz"}},
            {"entity_id":"device_tracker.tablet","state":"home","attributes":{"friendly_name":"Tablet"}},
            {"entity_id":"person.b","state":"not_home","attributes":{"friendly_name":"Beta"}},
            {"entity_id":"person.a","state":"home","attributes":{}},
            {"entity_id":"person.A B","state":"home"}
        ]"""
        assertEquals(listOf("person.b" to "Beta", "person.a" to "person.a", "device_tracker.tablet" to "Tablet"), CasaHA.lerPessoas(estados))
        assertTrue(CasaHA.lerPessoas("não é json").isEmpty())
    }

    @Test fun lojaDaTvNaoRepeteOsPlugins() {
        val loja = LojaCurada.semPlugins(LojaCurada.CATALOGO + LojaCurada.itemExtra("dono/app")).map { it.id }
        assertTrue("smarttube" in loja)
        assertTrue("gh:dono/app" in loja)
        PluginCatalog.itensLoja().forEach { assertFalse(it.id, it.id in loja) }
    }

    /** Quem não tem o MAC guardado guarda na TV: nenhum caminho manda mais ao painel. */
    @Test fun jogarNoPcAbreAConfiguracaoNaTv() {
        assertTrue("pcNaTv()" in CodeSource.file("JogosTurma.kt").readText().substringAfter("fun JogosActivity.jogarNoPc("))
        assertTrue("pcNaTv {" in CodeSource.file("ExtrasActivity.kt").readText())
    }
}
