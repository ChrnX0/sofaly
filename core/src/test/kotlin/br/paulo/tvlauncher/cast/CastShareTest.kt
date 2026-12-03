package br.paulo.tvlauncher.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastShareTest {
    private var now = 1_000L
    private fun share(ttl: Long = 10_000, max: Int = 8) = CastShare(ttl, { now }, maxEntries = max)
    private fun get(path: String, vararg h: String, method: String = "GET") =
        "$method $path HTTP/1.1\r\nHost: x\r\n" + h.joinToString("") { "$it\r\n" } + "\r\n"

    @Test fun caminhoTemFichaENomeSeguro() {
        val p = share().add("/mnt/usb/Férias 2026.jpg", 100, "image/jpeg", "Férias 2026.jpg")
        assertTrue(p, Regex("/cast/[0-9a-f]{32}/F_rias_2026\\.jpg").matches(p))
        assertEquals("arquivo", CastShare.safeName("..."))
        assertEquals("a_b_c.mp4", CastShare.safeName("a/b\\c.mp4"))
    }

    @Test fun fichasSaoDiferentes() {
        val s = share()
        assertNotEquals(s.add("/a", 1, "image/png", "a.png"), s.add("/a", 1, "image/png", "a.png"))
    }

    @Test fun getInteiroEHead() {
        val s = share(); val p = s.add("/f.mp4", 1000, "video/mp4", "f.mp4")
        val g = s.answer(get(p))
        assertEquals(200, g.status); assertEquals("1000", g.headers["Content-Length"]); assertEquals("/f.mp4", g.body!!.path)
        assertEquals(0L, g.start); assertEquals(1000L, g.length); assertEquals("video/mp4", g.headers["Content-Type"])
        val h = s.answer(get(p, method = "HEAD"))
        assertEquals(200, h.status); assertNull(h.body); assertEquals("1000", h.headers["Content-Length"])
    }

    @Test fun faixas() {
        val s = share(); val p = s.add("/f.mp4", 1000, "video/mp4", "f.mp4")
        var r = s.answer(get(p, "Range: bytes=0-99"))
        assertEquals(206, r.status); assertEquals("bytes 0-99/1000", r.headers["Content-Range"]); assertEquals(100L, r.length)
        r = s.answer(get(p, "range: bytes=900-"))
        assertEquals("bytes 900-999/1000", r.headers["Content-Range"]); assertEquals(900L, r.start); assertEquals(100L, r.length)
        r = s.answer(get(p, "Range: bytes=-50"))
        assertEquals("bytes 950-999/1000", r.headers["Content-Range"])
        r = s.answer(get(p, "Range: bytes=990-5000"))
        assertEquals("bytes 990-999/1000", r.headers["Content-Range"])
        assertEquals(416, s.answer(get(p, "Range: bytes=1000-")).status)
        assertEquals(416, s.answer(get(p, "Range: bytes=0-1,5-9")).status)
        assertEquals(416, s.answer(get(p, "Range: items=0-1")).status)
        assertEquals(416, s.answer(get(p, "Range: bytes=9-3")).status)
        assertEquals(0L, s.answer(get(p, "Range: bytes=-5000")).start)
    }

    @Test fun soAFichaCertaResponde() {
        val s = share(); val p = s.add("/segredo.jpg", 10, "image/jpeg", "s.jpg")
        assertEquals(404, s.answer(get("/cast/" + "0".repeat(32) + "/s.jpg")).status)
        assertEquals(404, s.answer(get("/cast/../etc/passwd")).status)
        assertEquals(404, s.answer(get("/")).status)
        assertEquals(404, s.answer(get("/painel/" + p.substringAfter("/cast/"))).status)
        assertEquals(405, s.answer(get(p, method = "POST")).status)
        assertEquals(400, s.answer("lixo").status)
        assertEquals(200, s.answer(get(p + "?x=1")).status)
    }

    @Test fun vencePorTempoERevoga() {
        val s = share(ttl = 5_000); val p = s.add("/a", 1, "image/png", "a.png")
        assertEquals(200, s.answer(get(p)).status)
        now += 5_000
        assertEquals(404, s.answer(get(p)).status); assertEquals(0, s.count())
        val q = s.add("/a", 1, "image/png", "a.png"); s.revokeAll()
        assertEquals(404, s.answer(get(q)).status)
    }

    @Test fun limiteDeFichasDescartaAMaisVelha() {
        val s = share(max = 2)
        val a = s.add("/1", 1, "image/png", "1.png"); val b = s.add("/2", 1, "image/png", "2.png"); val c = s.add("/3", 1, "image/png", "3.png")
        assertEquals(404, s.answer(get(a)).status); assertEquals(200, s.answer(get(b)).status); assertEquals(200, s.answer(get(c)).status)
    }

    @Test fun arquivoVazioResponde200SemCorpo() {
        val s = share(); val p = s.add("/v", 0, "image/png", "v.png")
        val r = s.answer(get(p)); assertEquals(200, r.status); assertNull(r.body); assertEquals("0", r.headers["Content-Length"])
    }
}
