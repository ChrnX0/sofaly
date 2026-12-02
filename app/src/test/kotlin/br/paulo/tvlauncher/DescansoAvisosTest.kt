package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.Aniversarios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Aniversário e próximo jogo na faixa do descanso (os mesmos avisos passivos da Ilha da home). */
class DescansoAvisosTest {
    @Test fun resumoDeAniversariosEhOPrimeiroMaisContagem() {
        assertNull(Aniversarios.resumo(emptyList()))
        assertEquals("Ana faz anos hoje", Aniversarios.resumo(listOf("Ana faz anos hoje")))
        assertEquals("Ana faz anos hoje  +2", Aniversarios.resumo(listOf("Ana faz anos hoje", "Bia amanhã", "Caio amanhã")))
    }

    @Test fun descansoLeAniversarioEJogoComAsMesmasRegrasDaHome() {
        val s = CodeSource.file("SleepingHome.kt").readText()
        assertTrue("aniversário na faixa do descanso", "Aniversarios.resumo(" in s && "R.string.an_rotulo" in s)
        assertTrue("jogo só com o cartão de placar ligado (como na home)", "Chave.CARTAO_PLACAR" in s && "LembretesTv.proximoJogo(" in s)
    }
}
