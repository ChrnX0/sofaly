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
}
