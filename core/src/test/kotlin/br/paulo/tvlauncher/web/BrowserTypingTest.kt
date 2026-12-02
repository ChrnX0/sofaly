package br.paulo.tvlauncher.web

import br.paulo.tvlauncher.web.BrowserTyping.Key
import br.paulo.tvlauncher.web.BrowserTyping.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserTypingTest {
    @Test fun foraDoModoDigitarODirecionalEhDoCursor() {
        for (k in listOf(Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT)) assertEquals(k.name, Route.MOVE_CURSOR, BrowserTyping.route(k, false))
        assertEquals(Route.TAP, BrowserTyping.route(Key.OK, false))
        assertEquals(Route.TAP, BrowserTyping.route(Key.ENTER, false))
        // VOLTAR e o resto seguem o Android (voltar página, fechar a tela).
        assertEquals(Route.DEFAULT, BrowserTyping.route(Key.BACK, false))
        assertEquals(Route.DEFAULT, BrowserTyping.route(Key.OTHER, false))
    }

    @Test fun digitandoEsquerdaDireitaEOTecladoVaoParaAPagina() {
        assertEquals(Route.TO_PAGE, BrowserTyping.route(Key.LEFT, true))
        assertEquals(Route.TO_PAGE, BrowserTyping.route(Key.RIGHT, true))
        assertEquals(Route.TO_PAGE, BrowserTyping.route(Key.OTHER, true))
        assertEquals(Route.TO_PAGE, BrowserTyping.route(Key.ENTER, true))   // Enter do teclado envia o formulário
    }

    @Test fun digitandoNinguemFicaPresoNoCampo() {
        assertEquals(Route.LEAVE_AND_MOVE, BrowserTyping.route(Key.UP, true))
        assertEquals(Route.LEAVE_AND_MOVE, BrowserTyping.route(Key.DOWN, true))
        assertEquals(Route.LEAVE, BrowserTyping.route(Key.BACK, true))
        assertEquals(Route.TAP, BrowserTyping.route(Key.OK, true))   // OK no campo reabre o teclado; fora dele sai
    }

    @Test fun soOTrueDoJavascriptLigaOModoDigitar() {
        assertTrue(BrowserTyping.isEditable("true"))
        assertTrue(BrowserTyping.isEditable(" true\n"))
        assertFalse(BrowserTyping.isEditable("false"))
        assertFalse(BrowserTyping.isEditable("null"))
        assertFalse(BrowserTyping.isEditable("\"true\""))
        assertFalse(BrowserTyping.isEditable(null))
    }

    @Test fun scriptCobreOsCamposDeTextoENaoOsBotoes() {
        for (t in listOf("text", "search", "email", "url", "tel", "password", "number")) assertTrue(t, "'$t'" in BrowserTyping.SCRIPT)
        for (t in listOf("checkbox", "radio", "submit", "button", "file")) assertFalse(t, "'$t'" in BrowserTyping.SCRIPT)
        assertTrue("isContentEditable" in BrowserTyping.SCRIPT)
        assertTrue("TEXTAREA" in BrowserTyping.SCRIPT)
        assertTrue("readOnly" in BrowserTyping.SCRIPT)
    }
}
