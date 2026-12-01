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
}
