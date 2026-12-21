package br.paulo.tvlauncher.web

import br.paulo.tvlauncher.web.VideoSniffer.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoSnifferTest {
    @Test fun reconheceExtensoesIgnorandoConsultaEMaiusculas() {
        assertEquals(Kind.HLS, VideoSniffer.kindOf("https://a.com/x/master.m3u8?token=1#t"))
        assertEquals(Kind.MP4, VideoSniffer.kindOf("http://a.com/V.MP4"))
        assertEquals(Kind.DASH, VideoSniffer.kindOf("https://a.com/s.mpd"))
        assertEquals(Kind.WEBM, VideoSniffer.kindOf("https://a.com/s.webm"))
    }

    @Test fun naoEVideo() {
        assertNull(VideoSniffer.kindOf("https://a.com/seg1.ts"))
        assertNull(VideoSniffer.kindOf("https://a.com/pagina"))
        assertNull(VideoSniffer.kindOf("https://a.com/pagina?arquivo=x.mp4"))
        assertNull(VideoSniffer.kindOf("https://site.mp4"))
        assertNull(VideoSniffer.kindOf("https://video.webm?a=1"))
        assertNull(VideoSniffer.kindOf("ftp://a.com/x.mp4"))
        assertNull(VideoSniffer.kindOf("blob:https://a.com/1234"))
    }

    @Test fun melhorPrimeiroSemRepetir() {
        val found = VideoSniffer.find(listOf(
            "https://a.com/1.mp4", "https://a.com/seg.ts", "https://a.com/m.m3u8", "https://a.com/1.mp4", "https://a.com/x.mpd",
        ))
        assertEquals(
            listOf("https://a.com/m.m3u8", "https://a.com/x.mpd", "https://a.com/1.mp4"),
            found.map { it.url },
        )
    }
}
