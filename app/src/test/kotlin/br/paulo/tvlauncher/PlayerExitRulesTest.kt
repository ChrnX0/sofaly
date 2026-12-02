package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.ErrosFiltrados
import br.paulo.tvlauncher.observer.PlayerExitRules
import br.paulo.tvlauncher.observer.PlayerExitRules.Saida
import br.paulo.tvlauncher.observer.RegistroErros
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** As saídas do :player que o Android guardou e viram entrada do registro de erros (caça 02/12/2026). */
class PlayerExitRulesTest {
    private val agora = 1_800_000_000_000L
    private fun saida(quando: Long, motivo: Int, processo: String = "tv.sofaly.launcher:player", importancia: Int = 100,
                      descricao: String? = null) =
        Saida(quando, processo, motivo, importancia, 0, descricao, 300_000L, 410_000L)

    @Test fun soAsNovasDoPlayerEAnormais() {
        val l = listOf(
            saida(agora - 5_000, PlayerExitRules.CRASH_NATIVE),
            saida(agora - 4_000, PlayerExitRules.LOW_MEMORY),                       // à vista: conta
            saida(agora - 3_000, PlayerExitRules.LOW_MEMORY, importancia = 400),    // no fundo: o normal do Android
            saida(agora - 2_000, PlayerExitRules.CRASH, processo = "tv.sofaly.launcher"),   // principal: o RegistroErros já vê
            saida(agora - 1_000, PlayerExitRules.USER_REQUESTED),
            saida(agora - 900, PlayerExitRules.PACKAGE_UPDATED),
        )
        val n = PlayerExitRules.novas(l, 0L, agora, emptyList())
        assertEquals(listOf(PlayerExitRules.CRASH_NATIVE, PlayerExitRules.LOW_MEMORY), n.map { it.motivo })
    }

    @Test fun naoRepeteOQueJaViu() {
        val l = listOf(saida(agora - 60_000, PlayerExitRules.CRASH_NATIVE), saida(agora - 1_000, PlayerExitRules.ANR))
        val marca = PlayerExitRules.marca(l, 0L)
        assertEquals(agora - 1_000, marca)
        assertTrue("lida a marca, nada é novo", PlayerExitRules.novas(l, marca, agora, emptyList()).isEmpty())
        // Uma saída nova depois da marca entra; as de antes não.
        val mais = l + saida(agora + 5_000, PlayerExitRules.CRASH_NATIVE)
        assertEquals(listOf(agora + 5_000), PlayerExitRules.novas(mais, marca, agora + 6_000, emptyList()).map { it.quando })
        // A marca nunca anda para trás (o Android pode devolver uma lista sem a mais nova).
        assertEquals(marca, PlayerExitRules.marca(listOf(saida(agora - 90_000, PlayerExitRules.ANR)), marca))
        assertEquals(marca, PlayerExitRules.marca(emptyList(), marca))
    }

    @Test fun primeiraLeituraSoOsUltimosDias() {
        val velha = saida(agora - PlayerExitRules.PRIMEIRA_LEITURA_MS - 1, PlayerExitRules.CRASH_NATIVE)
        val recente = saida(agora - 60_000, PlayerExitRules.CRASH_NATIVE)
        assertEquals(listOf(recente), PlayerExitRules.novas(listOf(velha, recente), 0L, agora, emptyList()))
    }

    @Test fun quedaJavaJaGravadaNaoEntraEmDobro() {
        val q = saida(agora - 10_000, PlayerExitRules.CRASH)
        assertTrue("o tratador do :player gravou 1 s antes", PlayerExitRules.novas(listOf(q), 0L, agora, listOf(q.quando - 1_000)).isEmpty())
        assertEquals("sem arquivo perto (o tratador não conseguiu gravar): entra", 1,
            PlayerExitRules.novas(listOf(q), 0L, agora, listOf(q.quando - 600_000)).size)
        // Nativa não passa pelo tratador: um arquivo perto não a esconde.
        val nativa = saida(agora - 10_000, PlayerExitRules.CRASH_NATIVE)
        assertEquals(1, PlayerExitRules.novas(listOf(nativa), 0L, agora, listOf(nativa.quando - 1_000)).size)
    }

    @Test fun repetidasDoAndroidViramUma() {
        val a = saida(agora - 5_000, PlayerExitRules.CRASH_NATIVE)
        assertEquals(1, PlayerExitRules.novas(listOf(a, a.copy()), 0L, agora, emptyList()).size)
    }

    @Test fun textoNoFormatoDoRegistro() {
        val s = saida(agora - 5_000, PlayerExitRules.CRASH_NATIVE, descricao = "crash\nlinha 2").copy(status = 11)
        val t = PlayerExitRules.texto(s, "1.0 (483661)", "Android 14 · Chromecast")
        assertTrue(t.startsWith("Quando: "))
        assertTrue(t.contains("\nVersão do launcher: 1.0 (483661)\n"))
        assertTrue(t.contains("\nThread: tv.sofaly.launcher:player (saída registrada pelo Android)\n"))
        assertTrue("só a primeira linha da descrição no resumo", t.contains("\nErro: ProcessExit_CRASH_NATIVE: crash\n"))
        assertTrue(t.contains("Motivo: CRASH_NATIVE (5) · sinal 11"))
        assertTrue(t.contains("Memória: pss 293 MB · rss 400 MB"))
        assertTrue(t.contains("Importância: 100 (à vista ou tocando)"))
        // O que os leitores do registro tiram dele: a versão (conta para esta build) e o tipo com o motivo.
        assertTrue(RegistroErros.daVersao(t, 483661))
        val f = ErrosFiltrados.filtrar(t)
        assertEquals("ProcessExit_CRASH_NATIVE", f.tipo)
        assertEquals(483661L, ErrosFiltrados.codigo(f.versao))
        // Sem descrição nem memória.
        val semNada = PlayerExitRules.texto(Saida(agora, "x:player", PlayerExitRules.LOW_MEMORY, 125, 0, null, 0, 0), "?", "a")
        assertTrue(semNada.contains("\nErro: ProcessExit_LOW_MEMORY\n"))
        assertTrue(semNada.contains("Memória: pss ? · rss ?"))
        assertFalse(semNada.contains("Descrição:"))
    }

    @Test fun soQuedaETravadaContamComoQueda() {
        // O resumo é o que o RegistroErros tira da linha "Erro:" (Entrada.resumo, que CompatibilidadeTv e Relatar contam).
        fun resumo(motivo: Int) = PlayerExitRules.texto(saida(agora, motivo, descricao = "desc"), "1.0 (1)", "a")
            .lineSequence().first { it.startsWith("Erro: ") }.removePrefix("Erro: ")
        for (m in listOf(PlayerExitRules.CRASH, PlayerExitRules.CRASH_NATIVE, PlayerExitRules.ANR))
            assertTrue(PlayerExitRules.nomeDoMotivo(m), PlayerExitRules.contaComoQueda(resumo(m)))
        // lmkd e sinal (inclusive o killProcess da migração de pacote) não marcam a versão como instável.
        for (m in listOf(PlayerExitRules.LOW_MEMORY, PlayerExitRules.SIGNALED, PlayerExitRules.EXCESSIVE_RESOURCE_USAGE,
                PlayerExitRules.INITIALIZATION_FAILURE))
            assertFalse(PlayerExitRules.nomeDoMotivo(m), PlayerExitRules.contaComoQueda(resumo(m)))
        assertFalse(PlayerExitRules.contaComoQueda("ProcessExit_LOW_MEMORY"))
        // Exceção Java (do tratador ou um erro tratado) continua contando, como antes.
        assertTrue(PlayerExitRules.contaComoQueda("OutOfMemoryError: Failed to allocate"))
        assertTrue(PlayerExitRules.contaComoQueda("?"))
    }

    @Test fun nomesDosMotivos() {
        assertEquals("LOW_MEMORY", PlayerExitRules.nomeDoMotivo(3))
        assertEquals("REASON_99", PlayerExitRules.nomeDoMotivo(99))
        assertFalse(PlayerExitRules.doPlayer("tv.sofaly.launcher"))
        assertFalse(PlayerExitRules.doPlayer(null))
        assertTrue(PlayerExitRules.doPlayer("br.paulo.tvlauncher:player"))
    }
}
