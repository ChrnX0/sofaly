package br.paulo.tvlauncher.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastRelayTest {
    @Test fun soRepassaOQueTemCredencial() {
        assertTrue(CastRelay.needsRelay("http://h.com:8080/live/user/pass/12.m3u8"))
        assertTrue(CastRelay.needsRelay("http://h.com/movie/user/pass/9.mp4"))
        assertTrue(CastRelay.needsRelay("http://h.com/user/pass/123"))
        // o programa que já passou leva a mesma senha, com minutos e início no meio do caminho (24/12/2026)
        assertTrue(CastRelay.needsRelay("http://h.com:8080/timeshift/user/pass/60/2026-12-24:20-00/12.m3u8"))
        assertTrue(CastRelay.needsRelay("https://u:p@h.com/a.m3u8"))
        assertTrue(CastRelay.needsRelay("https://h.com/get.php?username=a&password=b&type=m3u"))
        assertTrue(CastRelay.needsRelay("https://h.com/a.m3u8?token=abc"))
        assertFalse(CastRelay.needsRelay("https://cdn.exemplo.com/video/filme.mp4"))
        assertFalse(CastRelay.needsRelay("https://cdn.exemplo.com/a/b/c.m3u8"))
        assertFalse(CastRelay.needsRelay("rtmp://h.com/live/user/pass/1"))
    }

    @Test fun enderecoNossoNuncaERepassadoDeNovo() {
        assertFalse(CastRelay.needsRelay("http://192.168.1.5:40000/cast/" + "a".repeat(32) + "/123.jpg"))
        assertFalse(CastRelay.needsRelay("http://192.168.1.5:40000/relay/" + "a".repeat(32) + "/123.ts"))
    }

    @Test fun fichaCurtaSemCredencialEMesmaFichaParaMesmoEndereco() {
        val r = CastRelay()
        val a = r.add("http://h.com/live/user/pass/12.m3u8")
        assertTrue(a, a.startsWith("/relay/") && a.endsWith("/12.m3u8"))
        assertFalse(a.contains("user") || a.contains("pass"))
        assertEquals(a, r.add("http://h.com/live/user/pass/12.m3u8"))
        assertEquals(1, r.count())
        assertEquals("http://h.com/live/user/pass/12.m3u8", r.find(a.split('/')[2])!!.url)
        assertNull(r.find("0".repeat(32)))
    }

    @Test fun fichaGuardaAListaQueCitouOEndereco() {
        val r = CastRelay()
        val solto = r.add("http://h.com/a.ts")
        val deLista = r.add("http://h.com/a.ts", parent = "http://h.com/l.m3u8")
        // o mesmo endereço vindo de uma lista é outra ficha: o pai muda como ele é conferido
        assertTrue(solto != deLista)
        assertNull(r.find(solto.split('/')[2])!!.parent)
        assertEquals("http://h.com/l.m3u8", r.find(deLista.split('/')[2])!!.parent)
        assertEquals(deLista, r.add("http://h.com/a.ts", parent = "http://h.com/l.m3u8"))
    }

    @Test fun fichaVencePorOciosidadeERenovaComUso() {
        var t = 0L
        val r = CastRelay(ttlMs = 1000, clock = { t })
        val a = r.add("http://h.com/a.ts").split('/')[2]
        t = 800; assertNotNull(r.find(a))     // renova
        t = 1600; assertNotNull(r.find(a))
        t = 3000; assertNull(r.find(a))
    }

    @Test fun passaDoTetoTiraAMaisAntigaMasMantemAUsada() {
        val r = CastRelay(maxEntries = 3)
        val keep = r.add("http://h.com/lista.m3u8").split('/')[2]
        r.add("http://h.com/1.ts"); r.add("http://h.com/2.ts")
        r.find(keep)                                   // a lista é lida de novo: fica
        r.add("http://h.com/3.ts")
        assertNotNull(r.find(keep))
        assertEquals(3, r.count())
    }

    // Filme em HLS com mais de 2 h (24/12/2026): o aparelho lê a lista uma vez e pede o último segmento horas depois.
    @Test fun assistirUmSegmentoRenovaOsOutrosDaMesmaLista() {
        var t = 0L
        val r = CastRelay(ttlMs = 1000, clock = { t })
        val pai = "http://h.com/filme.m3u8"
        val primeiro = r.add("http://h.com/1.ts", parent = pai).split('/')[2]
        val ultimo = r.add("http://h.com/2.ts", parent = pai).split('/')[2]
        val deOutra = r.add("http://h.com/3.ts", parent = "http://h.com/outra.m3u8").split('/')[2]
        t = 800; assertNotNull(r.find(primeiro))
        t = 1500; assertNotNull("o fim do filme ainda vale", r.find(ultimo))
        assertNull("lista que ninguém lê mais vence", r.find(deOutra))
    }

    @Test fun listaMaiorQueOTetoCabeInteiraEAAoVivoNaoCresceSemFim() {
        val r = CastRelay(maxEntries = 5)
        r.listSeen("http://h.com/filme.m3u8", 20)
        val fichas = (1..20).map { r.add("http://h.com/$it.ts", parent = "http://h.com/filme.m3u8").split('/')[2] }
        fichas.forEach { assertNotNull(r.find(it)) }
        val vivo = CastRelay(maxEntries = 5)
        for (n in 1..200) { vivo.listSeen("http://h.com/vivo.m3u8", 3); for (k in n..n + 2) vivo.add("http://h.com/$k.ts", parent = "http://h.com/vivo.m3u8") }
        assertEquals(8, vivo.count())
    }

    @Test fun reescreveListaResolvendoRelativosEUri() {
        val src = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n#EXTINF:6,\nseg1.ts\n#EXTINF:6,\nhttp://outro.com/seg2.ts?x=1\n"
        val got = mutableListOf<String>()
        val out = CastRelay.rewritePlaylist(src, "http://h.com/live/u/p/1.m3u8") { got += it; "R${got.size}" }
        assertEquals(listOf("http://h.com/live/u/p/key.bin", "http://h.com/live/u/p/seg1.ts", "http://outro.com/seg2.ts?x=1"), got)
        assertEquals("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"R1\"\n#EXTINF:6,\nR2\n#EXTINF:6,\nR3\n", out)
    }

    @Test fun alvoLocalOuEstranhoSaiDaLista() {
        val out = CastRelay.rewritePlaylist("#EXTM3U\nhttp://127.0.0.1:8080/painel\nfile:///etc/passwd\nok.ts\n", "http://h.com/a.m3u8") { "R" }
        assertEquals("#EXTM3U\n\n\nR\n", out)
        assertFalse(CastRelay.allowedTarget("http://localhost/x"))
        assertFalse(CastRelay.allowedTarget("ftp://h.com/x"))
    }

    // Revisão de segurança 03/12/2026: o repasse não pode ser levado ao próprio painel da TV por um IPv4 escrito de outro jeito.
    @Test fun loopbackEscritoDeOutroJeitoTambemSaiDaLista() {
        for (h in listOf("0x7f.0.0.1", "0177.0.0.1", "127.1", "127.0.1", "0x7f000001", "017700000001", "2130706433", "0.0.0.0", "[::ffff:127.0.0.1]", "[::1]"))
            assertFalse(h, CastRelay.allowedTarget("http://$h:8080/x"))
        // endereços da rede de casa e da internet continuam valendo (a TV repassa de um NAS)
        for (h in listOf("192.168.1.20", "10.0.0.5", "8.8.8.8", "cdn.exemplo.com", "1.2.3", "300.1.1.1"))
            assertTrue(h, CastRelay.allowedTarget("http://$h/x"))
    }

    @Test fun reconheceLista() {
        assertTrue(CastRelay.isPlaylist("application/vnd.apple.mpegurl", "http://h/x"))
        assertTrue(CastRelay.isPlaylist("audio/x-mpegurl", "http://h/x"))
        assertTrue(CastRelay.isPlaylist(null, "http://h/a.m3u8?t=1"))
        assertFalse(CastRelay.isPlaylist("video/mp4", "http://h/a.mp4"))
    }

    // Revisão de segurança 04/12/2026: lista pública não alcança a rede de casa; o endereço cadastrado em casa segue livre.
    @Test fun listaPublicaNaoAlcancaRedeDeCasa() {
        val src = "#EXTM3U\nhttp://192.168.1.1/admin\nhttp://10.0.0.9/cam.ts\nhttp://169.254.1.1/x\nhttp://[fd00::1]/x\nhttp://[fe80::1]/x\nhttp://nas/x\nhttp://impressora.local/x\nhttp://8.8.8.8/ok.ts\nseg.ts\n"
        val out = CastRelay.rewritePlaylist(src, "https://h.com/a.m3u8") { "R" }
        assertEquals("#EXTM3U\n\n\n\n\n\n\n\nR\nR\n", out)
    }

    @Test fun listaDeCasaSegueLivre() {
        val out = CastRelay.rewritePlaylist("#EXTM3U\nhttp://192.168.1.9/seg.ts\n", "http://192.168.1.5:32400/a.m3u8") { "R" }
        assertEquals("#EXTM3U\nR\n", out)
        assertTrue(CastRelay.allowedHop("http://192.168.1.5/a", "http://192.168.1.9/b"))
        assertFalse(CastRelay.allowedHop("http://192.168.1.5/a", "http://127.0.0.1/b"))
    }

    @Test fun saltoDeRedirecionamentoDePublicoParaCasaERecusado() {
        assertFalse(CastRelay.allowedHop("https://h.com/a", "http://192.168.1.1/"))
        assertTrue(CastRelay.allowedHop("https://h.com/a", "https://cdn.h.com/b"))
        assertFalse(CastRelay.allowedHop("https://h.com/a", "http://0xc0a80101/"))   // 192.168.1.1 em hexa
    }

    @Test fun faixasDeCasaReconhecidas() {
        for (u in listOf("http://172.16.0.1", "http://172.31.255.1", "http://192.168.0.1:8080", "http://10.1.2.3", "http://169.254.9.9", "http://[fc00::1]", "http://tv", "http://x.home.arpa"))
            assertTrue(u, CastCompat.isPrivateHost(u))
        for (u in listOf("http://172.32.0.1", "http://172.15.0.1", "http://100.64.0.1", "http://1.1.1.1", "https://cdn.exemplo.com", "http://[2001:db8::1]"))
            assertFalse(u, CastCompat.isPrivateHost(u))
        assertTrue(CastCompat.isLoopbackOrLinkLocal("http://169.254.1.1/"))
        assertFalse(CastCompat.isLoopbackOrLinkLocal("http://192.168.1.1/"))
    }
}
