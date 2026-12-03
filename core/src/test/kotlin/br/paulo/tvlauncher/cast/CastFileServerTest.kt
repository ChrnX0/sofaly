package br.paulo.tvlauncher.cast

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.Socket

class CastFileServerTest {
    private val data = ByteArray(200_000) { (it % 251).toByte() }
    private var allowed = true
    private val srv = CastFileServer({ allowed }, hostFor = { "127.0.0.1" })
    @After fun down() = srv.stop()

    private fun url() = srv.publish("a b.jpg", "image/jpeg", data.size.toLong()) { s -> ByteArrayInputStream(data, s.toInt(), data.size - s.toInt()) }!!

    private fun req(url: String, vararg h: String, method: String = "GET"): Pair<String, ByteArray> {
        val port = url.substringAfter("127.0.0.1:").substringBefore('/').toInt()
        Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 5000
            s.getOutputStream().write(("$method /" + url.substringAfter("$port/") + " HTTP/1.1\r\nHost: x\r\n" + h.joinToString("") { "$it\r\n" } + "\r\n").toByteArray())
            val all = s.getInputStream().readBytes()
            val i = String(all, Charsets.ISO_8859_1).indexOf("\r\n\r\n")
            return String(all, 0, i, Charsets.ISO_8859_1) to all.copyOfRange(i + 4, all.size)
        }
    }

    @Test fun servArquivoInteiro() {
        val (h, b) = req(url())
        assertTrue(h, h.startsWith("HTTP/1.1 200 OK")); assertTrue(h.contains("Content-Type: image/jpeg"))
        assertTrue(b.contentEquals(data))
    }

    @Test fun servFaixa() {
        val (h, b) = req(url(), "Range: bytes=1000-1999")
        assertTrue(h, h.startsWith("HTTP/1.1 206")); assertTrue(h.contains("Content-Range: bytes 1000-1999/200000"))
        assertTrue(b.contentEquals(data.copyOfRange(1000, 2000)))
    }

    @Test fun headNaoMandaCorpo() {
        val (h, b) = req(url(), method = "HEAD")
        assertTrue(h.startsWith("HTTP/1.1 200")); assertEquals(0, b.size)
    }

    @Test fun recusaForaDaRede() {
        val u = url(); allowed = false
        val (h, b) = try { req(u) } catch (e: Exception) { "" to ByteArray(0) }
        assertTrue(!h.startsWith("HTTP/1.1 200")); assertEquals(0, b.size)
    }

    @Test fun fichaErradaDa404() {
        val u = url()
        val (h, _) = req(u.replace(Regex("/cast/[0-9a-f]{32}/"), "/cast/" + "0".repeat(32) + "/"))
        assertTrue(h, h.startsWith("HTTP/1.1 404"))
    }

    @Test fun semRedeNaoPublica() {
        val s = CastFileServer({ true }, hostFor = { null })
        assertNull(s.publish("a.jpg", "image/jpeg", 1) { ByteArrayInputStream(ByteArray(1)) })
    }

    /**
     * Confere o próprio socket, não um connect na porta: depois do close a porta efêmera volta ao sistema e outro teste
     * rodando ao mesmo tempo pode abri-la, e o connect passa (main vermelha em 03/12/2026, run 47132004676).
     */
    @Test fun stopFechaAPorta() {
        url()
        val s = srv.socket!!
        assertTrue(!s.isClosed)
        srv.stop()
        assertTrue(s.isClosed)
        assertNull(srv.socket)
    }
}
