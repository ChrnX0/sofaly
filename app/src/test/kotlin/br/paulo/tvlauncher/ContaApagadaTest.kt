package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.Lembretes
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.ContaApagada
import org.junit.Assert.assertEquals
import org.junit.Test

class ContaApagadaTest {
    private fun canal(id: String, nome: String) = Canal(id = id, nome = nome, numero = 1, url = "http://x.example/1.ts")
    private fun lembrete(canalId: String, nome: String, inicio: Long = 100) = Lembretes.Lembrete(canalId, nome, "Jogo", inicio, inicio + 50)

    private fun mover(lista: List<Lembretes.Lembrete>, canais: List<Canal>) =
        ContaApagada.mover(lista, "a", canais, { it.canalId }, { it.canalNome }, { it.inicio }) { l, novo -> l.copy(canalId = novo) }

    @Test fun passaParaAContaQueFicaESaiOQueSoEstavaNaApagada() {
        val canais = listOf(canal("a:1", "Globo  SP"), canal("b:9", "globo sp"), canal("a:2", "Só da A"), canal("b:2", "Outro"))
        val lista = listOf(lembrete("a:1", "Globo  SP"), lembrete("a:2", "Só da A"), lembrete("b:2", "Outro"))
        // "b:2" tem o mesmo número do canal apagado "a:2" mas outro nome: não vale como o mesmo canal.
        assertEquals(listOf("b:9", "b:2"), mover(lista, canais).map { it.canalId })
    }

    @Test fun naoRepeteOQueAOutraContaJaTinhaAgendado() {
        val canais = listOf(canal("a:1", "Globo"), canal("b:9", "Globo"))
        val lista = listOf(lembrete("a:1", "Globo"), lembrete("b:9", "Globo"), lembrete("a:1", "Globo", inicio = 500))
        assertEquals(listOf("b:9" to 100L, "b:9" to 500L), mover(lista, canais).map { it.canalId to it.inicio })
    }
}
