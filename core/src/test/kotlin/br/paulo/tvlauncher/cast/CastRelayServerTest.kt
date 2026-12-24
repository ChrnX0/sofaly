package br.paulo.tvlauncher.cast

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.Socket

/** O repasse com sockets de verdade e uma origem de mentira: a credencial nunca chega ao cliente. */
class CastRelayServerTest {
    private val video = ByteArray(100_000) { (it % 251).toByte() }
    private val asked = mutableListOf<Pair<String, Map<String, String>>>()
    /** (endereço buscado, lista que o citou): o repasse diz de onde veio cada busca (04/12/2026). */
    private val pais = mutableListOf<Pair<String, String?>>()
    private var originDown = false

    private fun up(code: Int, base: String, headers: Map<String, String>, body: ByteArray) = object : CastRelay.Upstream {
        override val code = code
        override val url = base
        override fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
        override fun stream(): InputStream = ByteArrayInputStream(body)
    }

    private val srv = CastFileServer({ true }, hostFor = { "127.0.0.1" }, fetch = { url, h, pai, use ->
        asked += url to h
        pais += url to pai
        if (originDown) throw IOException("caiu")
        when {
            url.endsWith("/1.m3u8") -> use(up(200, url, mapOf("Content-Type" to "application/vnd.apple.mpegurl"),
                "#EXTM3U\n#EXTINF:6,\nseg1.ts\n#EXTINF:6,\nseg2.ts\n".toByteArray()))
            url.endsWith(".ts") -> use(up(200, url, mapOf("Content-Type" to "video/mp2t", "Content-Length" to video.size.toString()), video))
            url.endsWith("/m.mp4") -> {
                val r = h["Range"]
                if (r == null) use(up(200, url, mapOf("Content-Type" to "video/mp4", "Content-Length" to video.size.toString()), video))
                else use(up(206, url, mapOf("Content-Type" to "video/mp4", "Content-Length" to "1000", "Content-Range" to "bytes 0-999/100000"), video.copyOf(1000)))
            }
            else -> use(up(404, url, emptyMap(), ByteArray(0)))
        }
    })
    @After fun down() = srv.stop()

    private fun get(url: String, vararg h: String, method: String = "GET"): Pair<String, ByteArray> {
        val port = url.substringAfter("127.0.0.1:").substringBefore('/').toInt()
        Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 5000
            s.getOutputStream().write(("$method /" + url.substringAfter("$port/") + " HTTP/1.1\r\nHost: x\r\n" + h.joinToString("") { "$it\r\n" } + "\r\n").toByteArray())
            val all = s.getInputStream().readBytes()
            val i = String(all, Charsets.ISO_8859_1).indexOf("\r\n\r\n")
            return String(all, 0, i, Charsets.ISO_8859_1) to all.copyOfRange(i + 4, all.size)
        }
    }

    // O receptor busca a lista HLS por XHR a partir do gstatic: sem CORS o Chromium bloqueia (ERR_FAILED na Sala, 03/12/2026)
    @Test fun respostasDoRepasseTrazemCors() {
        val u = srv.publishRelay("http://h.com/live/usuario/senha/1.m3u8", "VLC/3")!!
        val (h, b) = get(u, "Origin: https://www.gstatic.com")
        assertTrue(h, h.contains("Access-Control-Allow-Origin: *"))
        val seg = Regex("""http://127\.0\.0\.1:\d+/relay/\S+""").find(String(b))!!.value
        val (hs, _) = get(seg, "Origin: https://www.gstatic.com")
        assertTrue(hs, hs.contains("Access-Control-Allow-Origin: *") && hs.contains("Expose-Headers"))
        val (h404, _) = get(u.replace("/relay/", "/relay/zz"))
        assertTrue(h404, h404.startsWith("HTTP/1.1 404") && h404.contains("Access-Control-Allow-Origin: *"))
    }

    @Test fun preVooOptionsResponde204ComRange() {
        val u = srv.publishRelay("http://h.com/live/usuario/senha/1.m3u8", "VLC/3")!!
        val (h, b) = get(u, "Origin: https://www.gstatic.com", "Access-Control-Request-Method: GET", "Access-Control-Request-Headers: range", method = "OPTIONS")
        assertTrue(h, h.startsWith("HTTP/1.1 204") && h.contains("Access-Control-Allow-Origin: *") && h.contains("Access-Control-Allow-Headers: Range"))
        assertEquals(0, b.size)
        assertTrue("OPTIONS não pode buscar a origem", asked.isEmpty())
    }

    @Test fun listaVoltaReescritaSemCredencial() {
        val u = srv.publishRelay("http://h.com/live/usuario/senha/1.m3u8", "VLC/3")!!
        assertFalse(u, u.contains("usuario") || u.contains("senha"))
        val (h, b) = get(u)
        val body = String(b)
        assertTrue(h, h.startsWith("HTTP/1.1 200") && h.contains("mpegurl"))
        assertFalse(body, body.contains("usuario") || body.contains("senha") || body.contains("h.com"))
        val seg = body.lines().filter { it.startsWith("http://127.0.0.1:") }
        assertEquals(2, seg.size)
        assertEquals("VLC/3", asked.first().second["User-Agent"])
        // o segmento passa inteiro, pelo endereço novo, com o endereço real resolvido contra a lista
        val (h2, b2) = get(seg[0])
        assertTrue(h2, h2.startsWith("HTTP/1.1 200") && h2.contains("Content-Length: 100000"))
        assertTrue(b2.contentEquals(video))
        assertEquals("http://h.com/live/usuario/senha/seg1.ts", asked.last().first)
        // a lista veio do que a pessoa cadastrou (sem pai); o segmento, escrito pelo servidor da lista, leva a lista como pai
        assertNull(pais.first().second)
        assertEquals("http://h.com/live/usuario/senha/1.m3u8", pais.last().second)
    }

    @Test fun arquivoComFaixaPassaOCabecalhoRange() {
        val u = srv.publishRelay("http://h.com/movie/u/p/m.mp4")!!
        val (h, b) = get(u, "Range: bytes=0-999")
        assertTrue(h, h.startsWith("HTTP/1.1 206") && h.contains("Content-Range: bytes 0-999/100000"))
        assertEquals(1000, b.size)
        assertEquals("bytes=0-999", asked.last().second["Range"])
    }

    @Test fun headNaoMandaCorpoNemBuscaOFluxo() {
        val u = srv.publishRelay("http://h.com/movie/u/p/m.mp4")!!
        val (h, b) = get(u, method = "HEAD")
        assertTrue(h.startsWith("HTTP/1.1 200")); assertEquals(0, b.size)
    }

    @Test fun origemCaidaOuRecusaViraBadGatewaySemVazarEndereco() {
        val u = srv.publishRelay("http://h.com/movie/u/p/m.mp4")!!
        originDown = true
        val (h, _) = get(u)
        assertTrue(h, h.startsWith("HTTP/1.1 502"))
        assertFalse(h.contains("h.com"))
        originDown = false
        val (h2, _) = get(srv.publishRelay("http://h.com/outro.xyz")!!)
        assertTrue(h2, h2.startsWith("HTTP/1.1 502"))
    }

    @Test fun fichaDesconhecidaDa404ESoOQueFoiCadastradoSai() {
        val u = srv.publishRelay("http://h.com/movie/u/p/m.mp4")!!
        val (h, _) = get(u.replace(Regex("/relay/[0-9a-f]{32}/"), "/relay/" + "0".repeat(32) + "/"))
        assertTrue(h, h.startsWith("HTTP/1.1 404"))
        assertTrue(asked.isEmpty())
    }

    @Test fun recusaAlvoLocalSemRedeESemRepasse() {
        assertNull(srv.publishRelay("http://127.0.0.1:8080/painel"))
        assertNull(CastFileServer({ true }, hostFor = { null }, fetch = { _, _, _, _ -> }).publishRelay("http://h.com/a"))
        assertNull(CastFileServer({ true }, hostFor = { "127.0.0.1" }).publishRelay("http://h.com/a"))
    }

    // Filme em HLS (24/12/2026): 1200 segmentos numa lista só; com o teto de 512 fichas o 1º já respondia 404.
    @Test fun filmeComMaisSegmentosQueOTetoTocaDoComecoAoFim() {
        val lista = "#EXTM3U\n" + (1..1200).joinToString("") { "#EXTINF:6,\nseg$it.ts\n" }
        val filme = CastFileServer({ true }, hostFor = { "127.0.0.1" }, fetch = { url, _, _, use ->
            if (url.endsWith(".m3u8")) use(up(200, url, mapOf("Content-Type" to "application/vnd.apple.mpegurl"), lista.toByteArray()))
            else use(up(200, url, mapOf("Content-Type" to "video/mp2t"), url.substringAfterLast('/').toByteArray()))
        })
        try {
            val (_, corpo) = get(filme.publishRelay("http://h.com/movie/u/p/9.m3u8")!!)
            val segs = String(corpo).lines().filter { it.startsWith("http") }
            assertEquals(1200, segs.size)
            for (i in listOf(0, 599, 1199)) {
                val (h, b) = get(segs[i])
                assertTrue(h, h.startsWith("HTTP/1.1 200"))
                assertEquals("seg${i + 1}.ts", String(b))
            }
        } finally { filme.stop() }
    }

    /** Um fluxo que demora mais que o prazo da ficha (o filme inteiro num pedido só). */
    private fun lento(pedacos: Int) = object : InputStream() {
        private var n = 0
        override fun read(): Int = if (n++ < pedacos) { Thread.sleep(60); 1 } else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int { val r = read(); if (r < 0) return -1; b[off] = 1; return 1 }
    }

    @Test fun arquivoLongoDaTvNaoVenceEnquantoOAparelhoLe() {
        val s = CastFileServer({ true }, share = CastShare(ttlMs = 400), hostFor = { "127.0.0.1" })
        try {
            val u = s.publish("filme.mp4", "video/mp4", 15) { de -> if (de == 0L) lento(15) else ByteArrayInputStream(ByteArray(15)) }!!
            assertEquals(15, get(u).second.size)   // ~900 ms, mais que o dobro do prazo
            val (h, _) = get(u, "Range: bytes=5-")
            assertTrue(h, h.startsWith("HTTP/1.1 206"))   // avançar depois disso continua valendo
        } finally { s.stop() }
    }

    @Test fun repasseLongoNaoVenceEnquantoOAparelhoLe() {
        var vez = 0
        val s = CastFileServer({ true }, hostFor = { "127.0.0.1" }, relay = CastRelay(ttlMs = 400), fetch = { url, _, _, use ->
            val corpo = if (vez++ == 0) lento(15) else ByteArrayInputStream(ByteArray(3))
            use(object : CastRelay.Upstream {
                override val code = 200
                override val url = url
                override fun header(name: String): String? = null
                override fun stream() = corpo
            })
        })
        try {
            val u = s.publishRelay("http://h.com/movie/u/p/m.mp4")!!
            assertEquals(15, get(u).second.size)
            val (h, _) = get(u)
            assertTrue(h, h.startsWith("HTTP/1.1 200"))
        } finally { s.stop() }
    }
}

/** Fechar tudo: parar a transmissão, o receptor cair ou a origem travar não pode deixar fluxo aberto gastando Wi-Fi. */
class CastRelayCloseTest {
    private val upClosed = java.util.concurrent.CountDownLatch(1)
    private val upOpened = java.util.concurrent.CountDownLatch(1)

    /** Origem sem fim: 1 KB a cada 5 ms até alguém fechar. */
    private val srv = CastFileServer({ true }, hostFor = { "127.0.0.1" }, fetch = { url, _, _, use ->
        val endless = object : InputStream() {
            override fun read(): Int = 1
            override fun read(b: ByteArray, off: Int, len: Int): Int { Thread.sleep(5); upOpened.countDown(); return minOf(len, 1024) }
            override fun close() { upClosed.countDown() }
        }
        use(object : CastRelay.Upstream {
            override val code = 200
            override val url = url
            override fun header(name: String) = if (name.equals("Content-Type", true)) "video/mp2t" else null
            override fun stream(): InputStream = endless
        })
    })
    @After fun down() = srv.stop()

    private fun open(url: String): Socket {
        val port = url.substringAfter("127.0.0.1:").substringBefore('/').toInt()
        return Socket("127.0.0.1", port).also {
            it.soTimeout = 5000
            it.getOutputStream().write(("GET /" + url.substringAfter("$port/") + " HTTP/1.1\r\nHost: x\r\n\r\n").toByteArray())
        }
    }

    @Test fun pararAFonteFechaOFluxoEAPorta() {
        val s = open(srv.publishRelay("http://h.com/live/u/p/1.ts")!!)
        assertTrue(upOpened.await(3, java.util.concurrent.TimeUnit.SECONDS))
        srv.stop()
        assertTrue("o fluxo da origem devia fechar", upClosed.await(3, java.util.concurrent.TimeUnit.SECONDS))
        assertFalse(srv.listening())
        // o cliente vê o fim da conexão (leitura devolve -1 ou erro), não um fluxo que segue
        val fim = try { s.getInputStream().let { i -> var n: Int; do { n = i.read(ByteArray(4096)) } while (n > 0); n } } catch (_: IOException) { -1 }
        assertEquals(-1, fim)
        s.close()
    }

    @Test fun receptorQueCaiFechaAOrigem() {
        val s = open(srv.publishRelay("http://h.com/live/u/p/1.ts")!!)
        assertTrue(upOpened.await(3, java.util.concurrent.TimeUnit.SECONDS))
        s.close()   // o Chromecast sumiu no meio
        assertTrue("a origem devia fechar sozinha", upClosed.await(3, java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test fun depoisDePararAFichaNaoServeMaisEOEnderecoSome() {
        val url = srv.publishRelay("http://h.com/live/u/p/1.ts")!!
        srv.stop()
        assertFalse(srv.listening())
        val novo = srv.publishRelay("http://h.com/live/u/p/1.ts")!!   // reabre a porta, com ficha nova
        assertTrue(novo.substringAfter("/relay/").substringBefore('/') != url.substringAfter("/relay/").substringBefore('/'))
    }
}
