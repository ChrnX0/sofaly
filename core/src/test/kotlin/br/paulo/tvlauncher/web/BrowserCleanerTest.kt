package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserCleanerTest {
    @Test fun escondeEmVezDeApagar() {
        assertTrue(BrowserCleaner.SCRIPT.contains("display','none'"))
        assertFalse(BrowserCleaner.SCRIPT.contains(".remove()"))
        assertFalse(BrowserCleaner.SCRIPT.contains("innerHTML"))
    }

    @Test fun naoMexeNoModoLeitura() {
        assertTrue(BrowserCleaner.SCRIPT.contains(BrowserReader.ID))
    }

    @Test fun soBuscaCoberturaGrandeOuConsentimento() {
        val s = BrowserCleaner.SCRIPT
        assertTrue(s.contains("'fixed'") && s.contains("'sticky'"))
        assertTrue(s.contains("W*H*0.25"))
        assertTrue(s.contains("cookie") && s.contains("consent") && s.contains("aria-modal"))
    }

    @Test fun devolveUmNumeroTambemQuandoDaErro() {
        assertTrue(BrowserCleaner.SCRIPT.contains("return String(n)"))
        assertTrue(BrowserCleaner.SCRIPT.contains("return '0'"))
    }

    @Test fun parentesesEChavesFecham() {
        val s = BrowserCleaner.SCRIPT
        assertEquals(s.count { it == '(' }, s.count { it == ')' })
        assertEquals(s.count { it == '{' }, s.count { it == '}' })
        assertEquals(s.count { it == '[' }, s.count { it == ']' })
    }
}
