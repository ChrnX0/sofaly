package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserReaderTest {
    @Test fun scriptUsaTextContentENuncaInnerHtml() {
        assertTrue(BrowserReader.SCRIPT.contains("textContent"))
        assertFalse(BrowserReader.SCRIPT.contains("innerHTML"))
    }

    @Test fun scriptTemOsTresResultados() {
        listOf("'on'", "'off'", "'empty'").forEach { assertTrue(it, BrowserReader.SCRIPT.contains(it)) }
    }

    @Test fun parentesesEChavesFecham() {
        val s = BrowserReader.SCRIPT
        assertEquals(s.count { it == '(' }, s.count { it == ')' })
        assertEquals(s.count { it == '{' }, s.count { it == '}' })
    }

    @Test fun usaOIdDoContrato() {
        assertTrue(BrowserReader.SCRIPT.contains(BrowserReader.ID))
    }

    @Test fun pulaElementoQueContemOutroBloco() {
        // Lista dentro de lista (Wikipédia): o <li> de fora repetia o texto dos de dentro, tudo emendado num parágrafo.
        assertTrue(BrowserReader.SCRIPT.contains("e.querySelector('li,p,h1,h2,h3')"))
    }

    @Test fun mostraTituloEImagensGrandesSemCopiarHtml() {
        val s = BrowserReader.SCRIPT
        assertTrue(s.contains("document.title"))
        assertTrue(s.contains("createElement('img')"))
        assertTrue(s.contains("w<300"))          // ícones e rastreadores não entram
        assertFalse(s.contains("innerHTML"))
        assertFalse(s.contains("outerHTML"))
    }
}
