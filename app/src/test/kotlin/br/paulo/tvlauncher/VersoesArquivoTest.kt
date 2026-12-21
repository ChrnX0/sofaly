package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.player.Jellyfin
import br.paulo.tvlauncher.player.Plex
import br.paulo.tvlauncher.player.VersoesArquivo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Escolher a versão do arquivo" (Plex e Jellyfin/Emby): só pergunta com 2 ou mais; cada versão toca o seu arquivo. */
class VersoesArquivoTest {
    private val plex = ContaMidia("p1", ContaMidia.PLEX, "Plex", "http://nas:32400", token = "tok", usuarioId = "")

    private fun plexJson(vararg medias: String) = """{"MediaContainer":{"Metadata":[{"title":"Filme","type":"movie","ratingKey":"77","year":2021,
        "Media":[${medias.joinToString(",")}]}]}}"""

    private val m4k = """{"height":2160,"bitrate":15000,"container":"mkv","videoCodec":"hevc","Part":[{"key":"/library/parts/1/file.mkv"}]}"""
    private val m1080 = """{"videoResolution":"1080","bitrate":8000,"container":"mp4","videoCodec":"h264","Part":[{"key":"/library/parts/2/file.mp4"}]}"""

    @Test fun plexComDuasVersoesListaAsDuasEPerguntar() {
        val e = Plex.lerItens(plexJson(m4k, m1080), plex).single()
        assertEquals(listOf("4K · HEVC · MKV · 15 Mbps", "1080p · H.264 · MP4 · 8 Mbps"), e.versoes.map { it.rotulo })
        assertEquals("plex://p1/77?p=%2Flibrary%2Fparts%2F2%2Ffile.mp4", e.versoes[1].url)
        // A url de sempre continua sendo a da primeira versão.
        assertEquals(e.versoes[0].url, e.url)
        assertTrue(VersoesArquivo.perguntar(e.versoes))
    }

    @Test fun plexComUmaSoVersaoTocaDireto() {
        val e = Plex.lerItens(plexJson(m4k), plex).single()
        assertTrue(e.versoes.isEmpty())
    }

    @Test fun versaoComArquivoInvalidoNaoEntraEUmaSobraTocaDireto() {
        val ruim = """{"height":720,"Part":[{"key":"http://ataque.example/x"}]}"""
        assertTrue(Plex.lerItens(plexJson(m4k, ruim), plex).single().versoes.isEmpty())
    }

    @Test fun rotulosIguaisFicamDistintos() {
        val l = VersoesArquivo.distintas(listOf(VersoesArquivo.Versao("1080p", "a"), VersoesArquivo.Versao("1080p", "b")))
        assertEquals(listOf("1080p", "1080p (2)"), l.map { it.rotulo })
    }

    @Test fun textoDasPartes() {
        assertEquals("4K", VersoesArquivo.resolucao(2160)); assertEquals("1080p", VersoesArquivo.resolucao(1080))
        assertEquals("720p", VersoesArquivo.resolucao(720)); assertNull(VersoesArquivo.resolucao(0))
        assertEquals("8 Mbps", VersoesArquivo.taxa(8_000_000)); assertEquals("800 kbps", VersoesArquivo.taxa(800_000))
        assertEquals("4.2 GB", VersoesArquivo.tamanho(4_200_000_000L))
        assertEquals("reserva", VersoesArquivo.rotulo(null, null, null, null, null, "reserva"))
    }

    @Test fun jellyfinListaAsFontesComOMediaSourceId() {
        val json = """{"MediaSources":[
            {"Id":"abc123","Name":"Filme - 4K","Container":"mkv","Size":9000000000,"Bitrate":20000000,"MediaStreams":[{"Type":"Audio"},{"Type":"Video","Height":2160,"Codec":"hevc"}]},
            {"Id":"def456","Name":"Filme - 1080p","Container":"mp4","Size":3000000000,"Bitrate":8000000,"MediaStreams":[{"Type":"Video","Height":1080,"Codec":"h264"}]}]}"""
        val l = Jellyfin.lerVersoes(json, "c1", "item1")
        assertEquals(listOf("4K · HEVC · MKV · 20 Mbps · 9.0 GB", "1080p · H.264 · MP4 · 8 Mbps · 3.0 GB"), l.map { it.rotulo })
        assertEquals("jellyfin://c1/item1?s=def456", l[1].url)
        // Uma fonte só = toca direto.
        assertTrue(Jellyfin.lerVersoes("""{"MediaSources":[{"Id":"abc123"}]}""", "c1", "item1").isEmpty())
        assertTrue(Jellyfin.lerVersoes("lixo", "c1", "item1").isEmpty())
    }

    @Test fun jellyfinEnderecoDaFonteIdaEVolta() {
        val a = Jellyfin.lerUri("jellyfin://c1/item1?s=def456")!!
        assertEquals(Jellyfin.Alvo("c1", "item1", false, "def456"), a)
        assertTrue(Jellyfin.urlTocar(ContaMidia("c1", ContaMidia.JELLYFIN, "NAS", "http://nas:8096", token = "t", usuarioId = "u"), "item1", false, "def456")
            .endsWith("&MediaSourceId=def456"))
        // Sem fonte: igual a antes. Fonte com lixo: recusa.
        assertNull(Jellyfin.lerUri("jellyfin://c1/item1?s=a/../b")?.fonte)
        assertNull(Jellyfin.lerUri("jellyfin://c1/item1?s=%2F..%2F"))
        assertFalse(Jellyfin.urlTocar(ContaMidia("c1", ContaMidia.JELLYFIN, "NAS", "http://nas:8096", token = "t", usuarioId = "u"), "item1", false).contains("MediaSourceId"))
    }
}
