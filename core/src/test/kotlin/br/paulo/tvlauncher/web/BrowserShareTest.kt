package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserShareTest {
    @Test fun soPaginaHttpComTamanhoQueOQrLe() {
        assertEquals("https://g1.globo.com/a", BrowserShare.qrText("  https://g1.globo.com/a "))
        assertNull(BrowserShare.qrText(null))
        assertNull(BrowserShare.qrText(""))
        assertNull(BrowserShare.qrText("about:blank"))
        assertNull(BrowserShare.qrText("javascript:alert(1)"))
        assertNull(BrowserShare.qrText("https://a.com/" + "x".repeat(BrowserShare.MAX)))
        assertEquals(BrowserShare.MAX, BrowserShare.qrText("https://a.com/" + "x".repeat(BrowserShare.MAX - 14))!!.length)
    }
}
