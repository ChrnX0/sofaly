package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Revisão do #797: a pausa do modo infantil só serve se a criança não puder pular nem mexer no tempo. Estes testes leem o
 * código e garantem que pular o descanso e mudar "assistir/descansar" passam pelo PIN dos PAIS (não o da família, que a
 * criança pode saber), e que o PIN errado não pula.
 */
class KidsBreakPinTest {
    private fun corpo(arquivo: String, inicio: String): String {
        val s = CodeSource.file(arquivo).readText()
        val i = s.indexOf(inicio)
        assertTrue("não achei $inicio em $arquivo", i >= 0)
        return s.substring(i, minOf(s.length, i + 900))
    }

    @Test fun pinDosPaisNaoEODaFamilia() {
        val pin = corpo("PerfilCriancaTv.kt", "fun pedirPinPais(")
        assertTrue(pin.contains("PinTv.pedir(act, titulo, familia = false)"))
    }

    @Test fun pularODescansoPedePinESoPulaSeCerto() {
        val pular = corpo("KidsBreakTv.kt", "fun pular(")
        assertTrue(pular.contains("PerfilCriancaTv.pedirPinPais("))
        assertTrue(pular.contains("if (certo) fazer() else aoFim(false)"))
    }

    @Test fun mudarOTempoPedePinQuandoLigado() {
        val linha = corpo("ExtrasActivity.kt", "private fun linhaPausa(")
        assertTrue(linha.contains("PerfilCriancaTv.pedirPinPais("))
        assertTrue(linha.contains("if (certo) fazer()"))
    }
}
