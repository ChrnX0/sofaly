package br.paulo.tvlauncher.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Cópia binária do catálogo (15/12/2026): tem de devolver EXATAMENTE o que a leitura do JSON devolve, e só enquanto
 * o JSON for o mesmo de que ela saiu. Qualquer dúvida (JSON mudou, arquivo estragado ou cortado) = null, e a tela lê
 * o JSON como antes.
 */
class CatalogBinTest {
    private fun filmes(n: Int) = List(n) { i ->
        Filme("${100000 + i}", "A", "Filme ${i} — Ação \"x\" 😀", "Categoria ${i % 40}", if (i % 7 == 0) "" else "http://img.exemplo.invalid/f_$i.jpg",
            ((i % 90) / 10f).takeIf { it > 0f }, (1980 + i % 45).takeIf { i % 11 != 0 }, if (i % 2 == 0) "mkv" else "mp4",
            1_600_000_000L + i * 37L, (500000 + i).takeIf { i % 3 != 0 })
    }

    private fun series(n: Int) = List(n) { i ->
        Serie("${900000 + i}", "A", "Série $i 日本語", "Série ${i % 25}", "http://img.exemplo.invalid/s_$i.jpg",
            ((i % 90) / 10f).takeIf { it > 0f }, 1980 + i % 45, 1_600_000_000L + i * 53L, (700000 + i).takeIf { i % 4 != 0 })
    }

    private fun pasta(): File = Files.createTempDirectory("catbin").toFile()

    private fun jsonFilmes(dir: File, l: List<Filme>) = File(dir, "a.filmes.json").also { f -> f.writer().use { Vod.escreverFilmes(l, it) } }
    private fun jsonSeries(dir: File, l: List<Serie>) = File(dir, "a.series.json").also { f -> f.writer().use { Series.escreverSeries(l, it) } }

    @Test fun filmesDaCopiaSaoOsMesmosDoJson() {
        val dir = pasta()
        try {
            val json = jsonFilmes(dir, filmes(22_834))
            val doJson = Vod.filmesDeArquivo(json, "A")
            assertNull("sem cópia ainda", CatalogBin.lerFilmes(json, "A"))
            assertTrue(CatalogBin.gravarFilmes(json, CatalogBin.marca(json), doJson))
            val daCopia = CatalogBin.lerFilmes(json, "A")
            assertEquals(doJson, daCopia)
            // a categoria repetida é uma só cópia na memória, como na leitura do JSON
            assertSame(daCopia!![0].grupo, daCopia[40].grupo)
            assertSame(daCopia[0].extensao, daCopia[2].extensao)
            // a conta vem de quem lê, não do arquivo
            assertEquals("B", CatalogBin.lerFilmes(json, "B")!![0].fonteId)
        } finally { dir.deleteRecursively() }
    }

    @Test fun seriesDaCopiaSaoAsMesmasDoJson() {
        val dir = pasta()
        try {
            val json = jsonSeries(dir, series(7_277))
            val doJson = Series.seriesDeArquivo(json, "A")
            assertTrue(CatalogBin.gravarSeries(json, CatalogBin.marca(json), doJson))
            assertEquals(doJson, CatalogBin.lerSeries(json, "A"))
            assertNull("cópia de séries não serve como filmes", CatalogBin.lerFilmes(json, "A"))
        } finally { dir.deleteRecursively() }
    }

    @Test fun jsonNovoInvalidaACopia() {
        val dir = pasta()
        try {
            val json = jsonFilmes(dir, filmes(50))
            val marcaVelha = CatalogBin.marca(json)
            CatalogBin.gravarFilmes(json, marcaVelha, Vod.filmesDeArquivo(json, "A"))
            jsonFilmes(dir, filmes(60))   // download novo
            json.setLastModified(marcaVelha.second + 5_000)
            assertNull(CatalogBin.lerFilmes(json, "A"))
            // a conta mudou de endereço: PlayerCarga.envelhecerCache põe a data do JSON em 1
            CatalogBin.gravarFilmes(json, CatalogBin.marca(json), Vod.filmesDeArquivo(json, "A"))
            json.setLastModified(1L)
            assertNull(CatalogBin.lerFilmes(json, "A"))
        } finally { dir.deleteRecursively() }
    }

    @Test fun copiaEstragadaOuCortadaViraNull() {
        val dir = pasta()
        try {
            val json = jsonFilmes(dir, filmes(200))
            CatalogBin.gravarFilmes(json, CatalogBin.marca(json), Vod.filmesDeArquivo(json, "A"))
            val bin = CatalogBin.arquivo(json)
            val bytes = bin.readBytes()
            bin.writeBytes(bytes.copyOf(bytes.size - 10))
            assertNull("cortada", CatalogBin.lerFilmes(json, "A"))
            bin.writeBytes(ByteArray(64) { 7 })
            assertNull("lixo", CatalogBin.lerFilmes(json, "A"))
            bin.writeBytes(ByteArray(0))
            assertNull("vazia", CatalogBin.lerFilmes(json, "A"))
            json.delete()
            assertNull("sem o JSON a cópia não vale", CatalogBin.lerFilmes(json, "A"))
        } finally { dir.deleteRecursively() }
    }

    @Test fun naoDeixaTemporarioParaTras() {
        val dir = pasta()
        try {
            val json = jsonSeries(dir, series(30))
            CatalogBin.gravarSeries(json, CatalogBin.marca(json), Series.seriesDeArquivo(json, "A"))
            assertEquals(setOf("a.series.json", "a.series.json.bin"), dir.list()!!.toSet())
            assertTrue(dir.list()!!.all { PlayerArmazem.ehCatalogo(it) })
        } finally { dir.deleteRecursively() }
    }

    @Test fun copiaLeMaisRapidoQueOJson() {
        val dir = pasta()
        try {
            val json = jsonFilmes(dir, filmes(22_834))
            val l = Vod.filmesDeArquivo(json, "A")
            CatalogBin.gravarFilmes(json, CatalogBin.marca(json), l)
            repeat(2) { Vod.filmesDeArquivo(json, "A"); CatalogBin.lerFilmes(json, "A") }   // aquece o JIT
            val t0 = System.nanoTime(); Vod.filmesDeArquivo(json, "A"); val tJson = System.nanoTime() - t0
            val t1 = System.nanoTime(); CatalogBin.lerFilmes(json, "A"); val tBin = System.nanoTime() - t1
            println("catálogo 22.834 filmes: JSON ${tJson / 1_000_000} ms, cópia ${tBin / 1_000_000} ms")
            assertTrue("cópia ${tBin / 1_000_000} ms não é mais rápida que o JSON ${tJson / 1_000_000} ms", tBin < tJson)
        } finally { dir.deleteRecursively() }
    }
}
