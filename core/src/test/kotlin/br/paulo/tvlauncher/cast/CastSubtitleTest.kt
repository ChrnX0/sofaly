package br.paulo.tvlauncher.cast

import br.paulo.tvlauncher.player.LegendaAoLado
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastSubtitleTest {
    @Test fun srtViraVttComPontoNosTempos() {
        val v = CastSubtitle.toVtt("1\r\n00:00:01,500 --> 00:00:03,000\r\nOlá <i>mundo</i>\r\n\r\n2\r\n00:01:02,5 --> 00:01:04,25\r\nTchau\r\n")
        assertTrue(v, v.startsWith("WEBVTT\n\n"))
        assertTrue(v, "00:00:01.500 --> 00:00:03.000" in v)
        assertTrue(v, "00:01:02.500 --> 00:01:04.250" in v)   // milésimos curtos viram 3 dígitos
        assertTrue(v, "Olá <i>mundo</i>" in v)
        assertFalse(v, "," in v.lines().filter { "-->" in it }.joinToString("|"))
        assertFalse(v, "\r" in v)
    }

    @Test fun tempoSemHoraGanhaHora() {
        assertTrue("00:01:02.000 --> 00:01:04.000" in CastSubtitle.toVtt("1\n01:02,000 --> 01:04,000\nx\n"))
    }

    @Test fun vttContinuaVttESemMarcaAss() {
        val vtt = "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nOi\n"
        assertEquals(vtt, CastSubtitle.toVtt(vtt))
        assertFalse("{\\an8}" in CastSubtitle.toVtt("1\n00:00:01,000 --> 00:00:02,000\n{\\an8}Alto\n"))
        assertTrue("Alto" in CastSubtitle.toVtt("1\n00:00:01,000 --> 00:00:02,000\n{\\an8}Alto\n"))
    }

    @Test fun decodificaUtf8ComBomEWindows1252() {
        assertEquals("ação", CastSubtitle.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "ação".toByteArray(Charsets.UTF_8)))
        assertEquals("ação", CastSubtitle.decode("ação".toByteArray(charset("windows-1252"))))   // SRT antigo de Windows
    }

    @Test fun escolheOIdiomaDaTvSenaoSemIdiomaSenaoPrimeira() {
        fun a(n: String, m: String, i: String?) = LegendaAoLado.Achada(n, m, i)
        val srt = "application/x-subrip"
        val lista = listOf(a("f.en.srt", srt, "en"), a("f.pt-BR.srt", srt, "pt-BR"), a("f.srt", srt, null))
        assertEquals("f.pt-BR.srt", CastSubtitle.escolher(lista, "pt")!!.nome)
        assertEquals("f.srt", CastSubtitle.escolher(lista, "de")!!.nome)
        assertEquals("f.en.srt", CastSubtitle.escolher(lista.take(1), "de")!!.nome)
        assertEquals("f.ass", CastSubtitle.escolher(listOf(a("f.ass", "text/x-ssa", null)), "pt")!!.nome)   // ASS também vale (vira texto)
        assertNull(CastSubtitle.escolher(emptyList(), "pt"))
    }

    @Test fun loadLevaAFaixaLigada() {
        val job = CastSession.Job("http://192.168.1.10:1/f.mp4", "video/mp4", title = "F",
            subtitle = CastSession.Subtitle("http://192.168.1.10:1/cast/ab/f.vtt", "pt-BR", "pt-BR"))
        val s = CastSession(job); s.start()
        val out = s.onMessage(CastMessage("receiver-0", "sender-0", CastProtocol.NS_RECEIVER,
            """{"type":"RECEIVER_STATUS","status":{"applications":[{"appId":"${CastProtocol.DEFAULT_MEDIA_RECEIVER}","transportId":"tr-1","sessionId":"s-1"}]}}"""))
        val load = JSONObject(out.last().payload)
        val t = load.getJSONObject("media").getJSONArray("tracks").getJSONObject(0)
        assertEquals("TEXT", t.getString("type")); assertEquals("text/vtt", t.getString("trackContentType"))
        assertEquals("http://192.168.1.10:1/cast/ab/f.vtt", t.getString("trackContentId")); assertEquals("pt-BR", t.getString("language"))
        assertEquals(1, load.getJSONArray("activeTrackIds").getInt(0)); assertEquals(1, t.getInt("trackId"))
    }

    @Test fun semLegendaOLoadNaoMudou() {
        val m = JSONObject(CastProtocol.load(2, "tr-1", "http://a/f.mp4", "video/mp4").payload)
        assertFalse(m.has("activeTrackIds")); assertFalse(m.getJSONObject("media").has("tracks"))
    }

    @Test fun assViraVttSoTextoEmOrdem() {
        val ass = """
            [Script Info]
            Title: x

            [V4+ Styles]
            Format: Name, Fontname
            Style: Default,Arial

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Comment: 0,0:00:00.00,0:00:01.00,Default,,0,0,0,,nota do tradutor
            Dialogue: 0,0:00:05.50,0:00:07.00,Default,,0,0,0,,{\an8\i1}Segunda{\i0}, com vírgula\Nlinha dois
            Dialogue: 0,0:00:01.00,0:00:03.50,Default,,0,0,0,,Primeira\hfala
            Dialogue: 0,0:00:08.00,0:00:09.00,Default,,0,0,0,,{\pos(1,2)}
        """.trimIndent()
        val v = CastSubtitle.toVtt(ass)
        assertTrue(v, v.startsWith("WEBVTT\n\n"))
        assertTrue(v, v.indexOf("00:00:01.000 --> 00:00:03.500") in 0 until v.indexOf("00:00:05.500 --> 00:00:07.000"))
        assertTrue(v, "Primeira fala" in v); assertTrue(v, "Segunda, com vírgula\nlinha dois" in v)
        assertFalse(v, "nota do tradutor" in v); assertFalse(v, "{" in v); assertFalse(v, "00:00:08.000" in v)   // comentário e fala vazia não entram
    }

    @Test fun assComColunasEmOutraOrdem() {
        val v = CastSubtitle.fromAss("[Events]\nFormat: Marked, Text, End, Start\nDialogue: Marked=0,Olá,0:00:04.00,0:00:02.00\n")
        assertTrue(v, "00:00:02.000 --> 00:00:04.000\nOlá" in v)
    }
}
