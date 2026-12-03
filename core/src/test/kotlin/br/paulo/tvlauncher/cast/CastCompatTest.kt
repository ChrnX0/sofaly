package br.paulo.tvlauncher.cast

import br.paulo.tvlauncher.cast.CastCompat.Media
import br.paulo.tvlauncher.cast.CastCompat.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class CastCompatTest {
    @Test fun hlsComumToca() = assertEquals(Verdict.Ok, CastCompat.check(Media("https://x.tv/a.m3u8", "m3u8", "h264")))

    @Test fun drmNaoPassa() = assertEquals(Verdict.Drm, CastCompat.check(Media("https://x.tv/a.mpd", "mpd", drm = true)))

    @Test fun canalQueExigeRefererOuUserAgentNaoPromete() {
        assertEquals(Verdict.NeedsHeaders, CastCompat.check(Media("https://x.tv/a.m3u8", requiredHeaders = mapOf("Referer" to "https://site"))))
        assertEquals(Verdict.NeedsHeaders, CastCompat.check(Media("https://x.tv/a.m3u8", requiredHeaders = mapOf("User-Agent" to "VLC"))))
    }

    @Test fun urlLocalEOutroProtocoloNaoAlcancaOAparelho() {
        assertEquals(Verdict.LocalOnly, CastCompat.check(Media("http://127.0.0.1:8080/a.mp4", "mp4")))
        assertEquals(Verdict.LocalOnly, CastCompat.check(Media("http://localhost/a.mp4")))
        assertEquals(Verdict.NotHttp, CastCompat.check(Media("file:///sdcard/a.mp4")))
        assertEquals(Verdict.Ok, CastCompat.check(Media("http://192.168.1.10:8080/a.mp4", "mp4")))
    }

    @Test fun mkvNaoEstaNaListaDoGoogle() = assertEquals(Verdict.Container, CastCompat.check(Media("https://x.tv/a.mkv", "mkv")))

    @Test fun hevcSoEmModeloQueSuporta() {
        val m = Media("https://x.tv/a.mp4", "mp4", "hevc")
        assertEquals(Verdict.Codec, CastCompat.check(m, "Chromecast"))
        assertEquals(Verdict.Ok, CastCompat.check(m, "Chromecast Ultra"))
        assertEquals(Verdict.Ok, CastCompat.check(m, "Chromecast with Google TV"))
        assertEquals(Verdict.Ok, CastCompat.check(m, null))  // desconhecido: o teste real decide
    }

    @Test fun tipoMimeContaComoContainer() = assertEquals(Verdict.Ok, CastCompat.check(Media("https://x.tv/r", "audio/mpeg")))

    // cast-9
    @Test fun loopbackEmTodasAsGrafias() {
        val locais = listOf(
            "http://localhost/a.mp4", "http://localhost./a.mp4", "http://LOCALHOST:8080/x", "http://tv.localhost/x",
            "http://127.0.0.1/a", "http://127.1.2.3:8080/a", "http://[::1]:8080/a.mp4", "http://[::1]/a.mp4",
            "http://[::ffff:127.0.0.1]/x", "http://[0:0:0:0:0:0:0:1]/x", "http://0.0.0.0:9/x", "http://[::]/x",
            "http://user:pw@127.0.0.1:80/x", "http://2130706433/x", "http://[::1]?q=1", "http://127.0.0.1#f",
        )
        for (u in locais) assertEquals("deveria ser local: $u", Verdict.LocalOnly, CastCompat.check(Media(u, "mp4")))
    }

    @Test fun enderecosDeRedeNaoSaoLocais() {
        val ok = listOf(
            "http://192.168.1.10:8080/a.mp4", "http://10.0.0.2/a.mp4", "http://[2001:db8::1]:8080/a.mp4",
            "http://[fe80::1]/a.mp4", "http://169.254.1.1/a.mp4", "http://localhost.example.com/a.mp4",
            "http://127.example.com/a.mp4", "https://x.tv/a.mp4", "http://notlocalhost/a.mp4",
        )
        for (u in ok) assertEquals("não deveria ser local: $u", Verdict.Ok, CastCompat.check(Media(u, "mp4")))
    }

    @Test fun hostSemResolverNome() {
        assertEquals("::1", CastCompat.hostOf("http://[::1]:8080/a"))
        assertEquals("localhost", CastCompat.hostOf("http://u:p@localhost.:80/a"))
        assertEquals(null, CastCompat.hostOf("sem-esquema"))
    }
}
