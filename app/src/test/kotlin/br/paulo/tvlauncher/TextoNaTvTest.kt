package br.paulo.tvlauncher

import br.paulo.tvlauncher.input.TextoNaTv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextoNaTvTest {
    @Test fun painelAceitaAcentoMasNaoSimboloDeShell() {
        for (ok in listOf("ação", "São João 2", "café@x.com", "Ñandú", "netflix"))
            assertTrue(ok, TextoNaTv.validoPainel(ok))
        for (ruim in listOf(null, "", "a'b", "a;reboot", "\$(id)", "`id`", "a\nb", "a|b", "ç".repeat(101), "a\"b", "😀"))
            assertFalse(ruim.toString(), TextoNaTv.validoPainel(ruim))
    }

    @Test fun simbolosSoPelaAcessibilidade() {
        for (ok in listOf("P@ss#1!", "a'b", "a;b", "\$(id)", "50% & mais", "a\"b", "a|b", "ação!", "x".repeat(100)))
            assertTrue(ok, TextoNaTv.validoSimbolos(ok))
        for (ruim in listOf(null, "", "a\nb", "a\u0000b", "\r", "😀", "a\u2028b", "x".repeat(101)))
            assertFalse(ruim.toString(), TextoNaTv.validoSimbolos(ruim))
        // O que o shell aceita continua separado: nenhum texto com símbolo de shell vira `input text`.
        for (s in listOf("a'b", "a;reboot", "\$(id)", "`id`", "a|b", "a\"b"))
            assertFalse(s, TextoNaTv.validoPainel(s))
    }

    @Test fun textoLongoDoCelularVaiPelaAcessibilidade() {
        // O campo do celular deixa 500; a rota do painel recusava acima de 100 (colar uma URL ou senha longa dava 409).
        assertTrue(TextoNaTv.validoSimbolos("a".repeat(500), TextoNaTv.MAX_ACESSIBILIDADE))
        assertFalse(TextoNaTv.validoSimbolos("a".repeat(501), TextoNaTv.MAX_ACESSIBILIDADE))
        assertFalse(TextoNaTv.validoPainel("a".repeat(101)))   // o caminho do shell continua em 100
    }

    @Test fun mcpAceitaTudoMenosControle() {
        assertTrue(TextoNaTv.validoMcp("Olá! (teste) 😀", 500))
        assertFalse(TextoNaTv.validoMcp("a\u0000b", 500))
        assertFalse(TextoNaTv.validoMcp("", 500))
        assertFalse(TextoNaTv.validoMcp("abc", 2))
    }

    @Test fun caminho() {
        assertFalse(TextoNaTv.precisaAcessibilidade("netflix 123"))
        assertTrue(TextoNaTv.precisaAcessibilidade("ação"))
    }

    @Test fun semAcentoEJuntar() {
        assertEquals("acao Sao Joao", TextoNaTv.semAcento("ação São João"))
        assertEquals("cafe ", TextoNaTv.semAcento("café 😀"))
        assertEquals("ação", TextoNaTv.juntar("Buscar", true, "ação"))
        assertEquals("busca ação", TextoNaTv.juntar("busca ", false, "ação"))
        assertEquals("á", TextoNaTv.juntar(null, false, "á"))   // NFC: letra + acento = uma letra só
    }

    @Test fun avisoDoCelular() {
        assertTrue(TextoNaTv.deveAvisarCelular(true, "app.a", "", 0, 1000))
        assertFalse(TextoNaTv.deveAvisarCelular(false, "app.a", "", 0, 1000))
        assertFalse(TextoNaTv.deveAvisarCelular(true, "app.a", "app.a", 1000, 30_000))
        assertTrue(TextoNaTv.deveAvisarCelular(true, "app.b", "app.a", 1000, 30_000))
        assertTrue(TextoNaTv.deveAvisarCelular(true, "app.a", "app.a", 1000, 70_000))
    }
}
