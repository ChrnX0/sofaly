package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.SofyPrivacy
import br.paulo.tvlauncher.observer.SofyPrivacy.MASK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O que a IA do dono lê da tela (04/12/2026): só o que é do app; títulos, nomes e contatos viram "▢". */
class SofyPrivacyTest {
    private val v = SofyPrivacy.Vocabulary(listOf(
        "Nenhum alarme ligado", "Umidade %1\$d%%", "Hoje, %s", "Agenda", "Atualizado há %d h", "%s", "Ok"))

    private fun line(t: String) = SofyPrivacy.line(t, v)

    @Test fun textoDoAppVaiComoEstaInclusiveComNumero() {
        assertEquals("Nenhum alarme ligado", line("Nenhum alarme ligado"))
        assertEquals("Agenda", line("Agenda"))
        assertEquals("Umidade 62%", line("Umidade 62%"))
        assertEquals("Atualizado há 2 h", line("Atualizado há 2 h"))
    }

    @Test fun tituloDeCompromissoNomeEContatoViramMascara() {
        assertEquals("14:30 $MASK", line("14:30 Dentista da Ana"))
        assertEquals(MASK, line("Ana"))
        assertEquals(MASK, line("Paulo Eduardo"))
        assertEquals("Hoje, $MASK", line("Hoje, Aniversário da vovó"))   // o argumento do texto do app também é mascarado
        assertEquals("Hoje, 14:30", line("Hoje, 14:30"))
        assertFalse(line("Reunião com João Silva às 10:00").contains("João"))
        assertTrue(line("Reunião com João Silva às 10:00").contains("10:00"))
    }

    @Test fun placeholdersNumerosEUnidadesFicamParaAIAAcharDefeito() {
        assertEquals("null", line("null"))
        assertEquals("498783 h", line("498783 h"))
        assertTrue(line("Chance 130%").endsWith("130%"))
        assertEquals("NaN km", line("NaN km"))
        assertTrue(line("Temperatura undefined°").contains("undefined"))
    }

    @Test fun formatoGenericoSoNaoLiberaQualquerCoisa() {
        // "%s" sozinho não pode virar "casa tudo": um título solto continua mascarado
        assertEquals(MASK, line("Consulta com o Dr. Fulano"))
    }

    @Test fun semVocabularioNadaComLetraSai() {
        val vazio = SofyPrivacy.Vocabulary(emptyList())
        assertEquals(listOf(MASK, "12:30"), SofyPrivacy.mask(listOf("Agenda da Maria", "12:30"), vazio))
    }

    /** O único caminho do texto das telas à IA passa pelo mascaramento (e a ficha de conserto não leva o texto cru). */
    @Test fun revisorSoMandaTextoMascarado() {
        val src = CodeSource.file("SofyRulesTv.kt").readText()
        assertTrue(src.contains("SofyPrivacy.mask(texts, vocabulary(app))"))
        assertTrue(src.contains("SofyRules.prompt(screen, seen,"))
        assertTrue(src.contains("SofyRules.secondPrompt(screen, seen,"))
        assertFalse("a IA não pode receber os textos crus", src.contains("SofyRules.prompt(screen, texts,"))
        assertTrue(src.contains("SofyPrivacy.line(v, vocabulary(app))"))
    }
}
