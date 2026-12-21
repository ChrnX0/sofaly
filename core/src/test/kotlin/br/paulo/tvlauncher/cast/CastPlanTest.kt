package br.paulo.tvlauncher.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastPlanTest {
    private fun ok(r: CastPlan.Result) = (r as CastPlan.Result.Ok).job
    private fun why(r: CastPlan.Result) = (r as CastPlan.Result.Blocked).why

    @Test fun extensaoSemConsultaNemFragmento() {
        assertEquals("m3u8", CastPlan.extensionOf("https://a.com/x/live.M3U8?token=a.b#t.mp4"))
        assertNull(CastPlan.extensionOf("http://servidor:8080/usuario/senha/12345"))
        assertNull(CastPlan.extensionOf("http://servidor.com"))
        assertNull(CastPlan.extensionOf("http://servidor.com/pasta.v2/arquivo"))
    }

    @Test fun tipoPelaExtensaoESemExtensaoPeloAoVivo() {
        assertEquals("application/x-mpegURL", ok(CastPlan.of("https://a.com/c.m3u8", live = true)).contentType)
        assertEquals("video/mp4", ok(CastPlan.of("https://a.com/f.mp4", live = false)).contentType)
        assertEquals(CastCompat.Verdict.Container, why(CastPlan.of("https://a.com/u/p/9", live = true)))
        assertEquals("video/mp4", ok(CastPlan.of("https://a.com/u/p/9", live = false)).contentType)
        assertTrue(ok(CastPlan.of("https://a.com/c.m3u8", live = true)).live)
    }

    @Test fun xtreamAoVivoEmTsViraHls() {
        val j = ok(CastPlan.of("http://h.com:80/live/us/pw/123.ts?x=1", live = true))
        assertEquals("http://h.com:80/live/us/pw/123.m3u8?x=1", j.url)
        assertEquals("application/x-mpegURL", j.contentType)
    }

    @Test fun tsSoltoForaDoPadraoXtreamEBloqueado() {
        assertEquals(CastCompat.Verdict.Container, why(CastPlan.of("https://a.com/canal.ts", live = true)))
        assertEquals(CastCompat.Verdict.Container, why(CastPlan.of("https://a.com/video.m2ts", live = false)))
    }

    @Test fun trazTituloImagemEPosicao() {
        val j = ok(CastPlan.of("https://a.com/f.mp4", live = false, title = "Filme", imageUrl = "https://a.com/i.jpg", startSeconds = 90.0))
        assertEquals("Filme", j.title); assertEquals("https://a.com/i.jpg", j.imageUrl); assertEquals(90.0, j.startSeconds!!, 0.0)
    }

    @Test fun bloqueiaOQueONaoTocaNoChromecast() {
        assertEquals(CastCompat.Verdict.LocalOnly, why(CastPlan.of("http://localhost:8096/v.mp4", live = false)))
        assertEquals(CastCompat.Verdict.NeedsHeaders, why(CastPlan.of("https://a.com/c.m3u8", userAgent = "VLC/3", live = true)))
        assertEquals(CastCompat.Verdict.NotHttp, why(CastPlan.of("rtmp://a.com/c", live = true)))
        assertEquals(CastCompat.Verdict.Container, why(CastPlan.of("https://a.com/f.mkv", live = false)))
    }

    @Test fun radioSemExtensaoUsaOCodecDoCatalogo() {
        fun tipo(codec: String) = ok(CastPlan.of("http://stream.exemplo.com:8000/live", live = true, audio = true, codec = codec)).contentType
        assertEquals("audio/mpeg", tipo("MP3")); assertEquals("audio/mpeg", tipo(""))
        assertEquals("audio/aac", tipo("AAC+")); assertEquals("audio/ogg", tipo("OGG"))
        // Extensão conhecida vale mais que o codec.
        assertEquals("application/x-mpegURL", ok(CastPlan.of("https://a.com/r.m3u8", live = true, audio = true, codec = "MP3")).contentType)
        assertTrue(ok(CastPlan.of("http://stream.exemplo.com:8000/live", live = true, audio = true)).live)
    }

    @Test fun arquivoDaTvSoPublicaSeOFormatoToca() {
        // Formato que o receptor padrão não toca: nada deve ser publicado na rede da casa (CastFiles.paraJob recusa antes).
        for (n in listOf("filme.mkv", "FILME.MKV", "serie.avi", "clipe.wmv", "video.flv", "video.mov", "video.3gp", "gravacao.ts", "x.rmvb"))
            assertFalse(n, CastPlan.localFileOk(n))
        for (n in listOf("filme.mp4", "FILME.MP4", "musica.mp3", "som.m4a", "som.flac", "foto.jpg", "foto.PNG", "anim.webp", "video.webm", "Férias 2026.mp4"))
            assertTrue(n, CastPlan.localFileOk(n))
        // Sem extensão o app assume MP4 (igual a antes); nome só de pontos vira "arquivo".
        assertTrue(CastPlan.localFileOk("video")); assertTrue(CastPlan.localFileOk("..."))
    }

    @Test fun legendaDeFora_naoViajaNoLoad() {
        // Limite conhecido (04/12/2026): o Job e o LOAD não têm faixas de texto; uma legenda .srt ao lado do arquivo NÃO vai ao Chromecast.
        val job = ok(CastPlan.of("https://a.com/f.mp4", live = false, title = "Filme"))
        val load = CastProtocol.load(5, "tr-1", job.url, job.contentType, job.live, job.title)
        assertFalse(load.payload, load.payload.contains("tracks"))
        assertFalse(load.payload, load.payload.contains("activeTrackIds"))
    }
}
