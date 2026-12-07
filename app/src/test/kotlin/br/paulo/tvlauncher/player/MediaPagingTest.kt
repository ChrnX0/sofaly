package br.paulo.tvlauncher.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Caça r27 (media-4, media-5): pastas grandes do Jellyfin/Emby e do Plex em páginas, até o total do servidor. */
class MediaPagingTest {
    private val conta = ContaMidia("c1", ContaMidia.JELLYFIN, "NAS", "http://nas:8096", token = "t", usuarioId = "u1")

    /** Um "servidor" com [total] itens que respeita início e tamanho da página e conta os pedidos. */
    private class Servidor(val total: Int, val dizTotal: Boolean = true, val ignoraInicio: Boolean = false) {
        var pedidos = 0
        fun pagina(inicio: Int): MediaPaging.Page<String> {
            pedidos++
            val de = if (ignoraInicio) 0 else inicio
            val itens = (de until minOf(total, de + MediaPaging.PAGE)).map { "i$it" }
            return MediaPaging.Page(itens, itens.size, if (dizTotal) total else null)
        }
    }

    @Test fun juntaTodasAsPaginas() {
        val s = Servidor(2_345)
        val l = MediaPaging.collect({ it }) { s.pagina(it) }
        assertEquals(2_345, l.size)
        assertEquals("i0", l.first()); assertEquals("i2344", l.last())
        assertEquals(8, s.pedidos)
    }

    @Test fun semTotalParaNaPaginaIncompleta() {
        val s = Servidor(650, dizTotal = false)
        assertEquals(650, MediaPaging.collect({ it }) { s.pagina(it) }.size)
        assertEquals(3, s.pedidos)
        val exato = Servidor(MediaPaging.PAGE, dizTotal = false)
        assertEquals(MediaPaging.PAGE, MediaPaging.collect({ it }) { exato.pagina(it) }.size)
        assertEquals("página cheia pede mais uma, que vem vazia", 2, exato.pedidos)
    }

    @Test fun servidorQueNaoPaginaNaoPrendeNoLaco() {
        val s = Servidor(5_000, ignoraInicio = true)
        assertEquals(MediaPaging.PAGE, MediaPaging.collect({ it }) { s.pagina(it) }.size)
        assertEquals(2, s.pedidos)
    }

    @Test fun tetoNaMemoria() {
        val s = Servidor(50_000)
        assertEquals(MediaPaging.MAX_ITEMS, MediaPaging.collect({ it }) { s.pagina(it) }.size)
        assertTrue(s.pedidos <= MediaPaging.MAX_ITEMS / MediaPaging.PAGE + 1)
    }

    @Test fun paginaDoJellyfinEDoPlexTrazemTotalERecebidos() {
        val j = Jellyfin.lerPagina("""{"Items":[{"Id":"a1","Name":"Filme","MediaType":"Video"},{"Name":"sem id"}],"TotalRecordCount":1500}""", conta)
        assertEquals(listOf("a1"), j.items.map { it.id }); assertEquals(2, j.received); assertEquals(1500, j.total)
        val p = Plex.lerPagina("""{"MediaContainer":{"size":2,"totalSize":7000,"Metadata":[{"title":"F","type":"movie","ratingKey":"5",""" +
            """"Media":[{"Part":[{"key":"/library/parts/9/f.mkv"}]}]},{"title":"S","key":"/library/metadata/6/children"}]}}""", conta)
        assertEquals(2, p.received); assertEquals(7000, p.total)
        assertEquals(listOf(true, false), p.items.map { it.pasta })   // pastas primeiro
        assertFalse(MediaPaging.next(0, 0, 10, 0, false) != null)
    }

    @Test fun listarDoJellyfinNaoPedeMaisMediaSources() {
        val fonte = br.paulo.tvlauncher.CodeSource.file("Jellyfin.kt").readText()
        // Só o pedido de UM item (escolher versão, em fun versoes) pode pedir MediaSources; a listagem nunca.
        assertEquals("MediaSources (faixas de cada filme) estourava o teto da resposta", 1, Regex("Fields=MediaSources").findAll(fonte).count())
        assertTrue(fonte.substringAfter("fun versoes(").substringBefore("fun lerVersoes").contains("Fields=MediaSources"))
        assertTrue("StartIndex" in fonte && "MediaPaging.collect" in fonte)
        assertTrue("X-Plex-Container-Size=5000" !in br.paulo.tvlauncher.CodeSource.file("Plex.kt").readText())
    }
}
