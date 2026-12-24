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

    @Test fun anrTakesOnlyMainThreadCodeLines() {
        val trace = "----- pid 1 at 2026 -----\nCmd line: tv.sofaly.launcher\n\n" +
            "\"Signal Catcher\" daemon prio=10 tid=2 Runnable\n  at x.Other.run(Other.java:1)\n\n" +
            "\"main\" prio=5 tid=1 Blocked\n  | state=S secret=https://iptv.example/user:senha\n" +
            "  at br.paulo.tvlauncher.MainActivity.carregar(MainActivity.kt:120)\n" +
            "  - waiting to lock <0x1> held by thread 9 senha=abc\n" +
            "  at android.os.Handler.dispatchMessage(Handler.java:106)\n\n" +
            "\"pool-1\" prio=5 tid=9 Native\n  at y.Pool.run(Pool.java:2)\n"
        val chain = SentryEnvelope.parseAnr(trace)
        assertEquals(1, chain.size)
        assertEquals("ANR", chain[0].type)
        assertEquals(listOf("carregar", "dispatchMessage"), chain[0].frames.map { it.function })
        val json = SentryEnvelope.event("a".repeat(32), 1L, "p@1", "m", "14", chain, fatal = false).toString()
        assertFalse(json.contains("senha")); assertFalse(json.contains("iptv"))
        assertTrue(SentryEnvelope.parseAnr("nada").isEmpty())
    }

    @Test fun slowEventHasOnlyNumbersAndFixedText() {
        val ev = SentryEnvelope.slowEvent("b".repeat(32), 1L, "p@1", "m", "14", 48, 31)
        assertEquals("Slow frames after update", ev.getJSONObject("message").getString("formatted"))
        assertEquals("48", ev.getJSONObject("tags").getString("p90_ms"))
        assertEquals("31", ev.getJSONObject("tags").getString("p90_before_ms"))
        assertEquals(2, ev.getJSONArray("fingerprint").length())
    }

    @Test fun resumoDoCicloDizOMotivoSemTextoDoErro() {
        assertTrue(SentryEnvelope.summary(0, 0, 0, null).startsWith("nada na fila"))
        assertEquals("na fila 3: enviados 1, cortados pelo teto do dia 2", SentryEnvelope.summary(3, 1, 2, null))
        assertEquals("post 403 (na fila 2, enviados 0)", SentryEnvelope.summary(2, 0, 0, "post 403"))
    }

    /** O envio que falhou devolve só a vaga dele: antes a conta do dia zerava, e o teto deixava de valer. */
    @Test fun falhaDevolveSoAVagaDela() {
        val m = HashMap<String, Int>()
        SentryEnvelope.allow(m, "a"); SentryEnvelope.allow(m, "a"); SentryEnvelope.allow(m, "b")
        SentryEnvelope.giveBack(m, "b")
        assertEquals(mapOf("a" to 2, "*" to 2), m)
        assertFalse("o teto de \"a\" continua valendo", SentryEnvelope.allow(m, "a"))
        assertTrue("a vaga de \"b\" voltou", SentryEnvelope.allow(m, "b"))
        SentryEnvelope.giveBack(m, "nunca saiu")
        assertEquals(2, m["*"])
    }
}
