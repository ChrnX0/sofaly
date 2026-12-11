package br.paulo.tvlauncher.observer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SentryEnvelopeTest {
    private val texto = """
        Quando: 11/12/2026 10:00:00
        Versão do launcher: 1.0 (1)
        Erro: IllegalStateException: http://iptv.exemplo/lista.m3u?user=maria

        java.lang.RuntimeException: falha ao abrir http://iptv.exemplo/lista.m3u?user=maria
        	at br.paulo.tvlauncher.player.Lista.abrir(Lista.kt:42)
        	at br.paulo.tvlauncher.MainActivity.onCreate(MainActivity.kt:10)
        Caused by: java.lang.IllegalStateException: senha=1234
        	at br.paulo.tvlauncher.Http.call(Http.kt:99)
        	... 5 more
    """.trimIndent()

    @Test fun dsnValidoEInvalido() {
        val d = SentryEnvelope.parseDsn("https://0123456789abcdef0123456789abcdef@o123.ingest.us.sentry.io/456")
        assertNotNull(d)
        assertEquals("https://o123.ingest.us.sentry.io/api/456/envelope/", d!!.url)
        assertNull(SentryEnvelope.parseDsn(""))
        assertNull(SentryEnvelope.parseDsn("http://x@y/1"))
    }

    @Test fun pilhaSemMensagem() {
        val c = SentryEnvelope.parseStack(texto)
        assertEquals(listOf("java.lang.RuntimeException", "java.lang.IllegalStateException"), c.map { it.type })
        assertEquals("abrir", c[0].frames[0].function)
        assertEquals(42, c[0].frames[0].lineno)
        val ev = SentryEnvelope.event("a".repeat(32), 1_000L, "tv.sofaly.launcher@1", "TV", "14", c, true).toString()
        // o que a pessoa pode ter escrito nunca sai
        assertFalse(ev.contains("maria")); assertFalse(ev.contains("1234")); assertFalse(ev.contains("iptv.exemplo"))
        assertTrue(ev.contains("RuntimeException"))
    }

    @Test fun mesmaQuedaMesmaImpressao() {
        val a = SentryEnvelope.parseStack(texto)
        assertEquals(SentryEnvelope.fingerprint(a), SentryEnvelope.fingerprint(SentryEnvelope.parseStack(texto.replace("maria", "outra"))))
    }

    @Test fun tetoPorImpressaoETotal() {
        val m = HashMap<String, Int>()
        assertTrue(SentryEnvelope.allow(m, "x")); assertTrue(SentryEnvelope.allow(m, "x"))
        assertFalse(SentryEnvelope.allow(m, "x"))
        for (i in 0 until 20) SentryEnvelope.allow(m, "f$i")
        assertEquals(SentryEnvelope.TOTAL, m["*"])
    }

    @Test fun envelopeTemTresLinhas() {
        val d = SentryEnvelope.parseDsn("https://0123456789abcdef0123456789abcdef@o1.ingest.us.sentry.io/2")!!
        val ev = SentryEnvelope.event("b".repeat(32), 0L, "r", "TV", "14", SentryEnvelope.parseStack(texto), false)
        assertEquals(3, SentryEnvelope.envelope(d, ev, 0L).trim().lines().size)
    }
}
