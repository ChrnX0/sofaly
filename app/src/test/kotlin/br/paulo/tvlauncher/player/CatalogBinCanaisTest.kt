package br.paulo.tvlauncher.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Cópia binária dos canais da TV ao vivo (15/12/2026): a lista lida da cópia tem de ser EXATAMENTE a lida do JSON, nas
 * duas espécies de conta (Xtream remonta o endereço com a conta; M3U guarda o endereço e refaz ids antigos), e só vale
 * enquanto o JSON for o mesmo de que ela saiu.
 */
class CatalogBinCanaisTest {
    private val m3u = PlayerDados.criar("a1", "Casa", FonteTv.TIPO_M3U, "http://exemplo.invalid/lista.m3u").getOrThrow()
    private val xt = PlayerDados.criar("b2", "", FonteTv.TIPO_XTREAM, "servidor.invalid:8080", "ana", "s&nh@").getOrThrow()

    private fun pasta(): File = Files.createTempDirectory("catbin-canais").toFile()

    private fun canais(n: Int, xtream: Boolean) = List(n) { i ->
        Canal(if (xtream) "x${1000 + i}" else "c$i", "Canal $i — Ação \"x\" 😀 日本", i + 1, "Grupo ${i % 30}",
            if (i % 5 == 0) "" else "http://logo.invalid/$i.png", "http://video.invalid/u/p/$i.ts",
            if (i % 4 == 0) "" else "g$i.br", if (i % 9 == 0) "Agente/1.0" else "", i % 8, if (i % 3 == 0) 0L else 1_600_000_000L + i,
            if (i % 13 == 0) "repetido" else "")
    }

    private fun json(dir: File, nome: String, texto: String) = File(dir, nome).also { it.writeText(texto) }

    private fun confere(fonte: FonteTv, texto: String) {
        val dir = pasta()
        try {
            val arq = json(dir, "${fonte.id}.canais.json", texto)
            val doJson = PlayerDados.canaisDeJson(arq.readText(), fonte)
            assertTrue(doJson.isNotEmpty())
            assertNull("sem cópia ainda", CatalogBin.lerCanais(arq))
            val guardados = PlayerDados.guardadosDeArray(org.json.JSONArray(arq.readText()))
            assertTrue(CatalogBin.gravarCanais(arq, CatalogBin.marca(arq), guardados))
            val daCopia = CatalogBin.lerCanais(arq)!!
            assertEquals(guardados, daCopia)
            assertEquals(doJson, PlayerDados.canaisDeGuardados(daCopia, fonte))
            if (daCopia.size > 30) assertSame("o grupo repetido é uma só cópia na memória", daCopia[0].grupo, daCopia[30].grupo)
            assertNull("cópia de canais não serve como filmes", CatalogBin.lerFilmes(arq, fonte.id))
        } finally { dir.deleteRecursively() }
    }

    @Test fun xtreamDaCopiaIgualAoJson() = confere(xt, PlayerDados.canaisParaJson(canais(2_792, xtream = true), xt))

    @Test fun m3uDaCopiaIgualAoJson() = confere(m3u, PlayerDados.canaisParaJson(canais(2_792, xtream = false), m3u))

    @Test fun m3uAntigoComUrlComoIdRefazIdsIgual() {
        // cache de antes do id estável: o id é a própria URL; a leitura refaz os ids (e tem de refazer igual pela cópia)
        val antigos = canais(120, xtream = false).map { it.copy(id = it.url) }
        confere(m3u, PlayerDados.canaisParaJson(antigos, m3u))
    }

    @Test fun jsonComCamposFaltandoOuEstranhos() {
        // item que não é objeto, campos ausentes, "arq" como texto decimal, "add" negativo, URL não aceita
        confere(m3u, """[1,{"id":"a","url":"http://v.invalid/1.ts","arq":"7.0","add":-5},{"id":"b","url":"rtmp://v.invalid/2"},""" +
            """{"id":"c","nome":"C","n":3,"g":"G","url":"http://v.invalid/3.ts","guia":"g","ua":"U","dg":"d"}]""")
    }

    @Test fun lerDoArquivoUsaECriaACopia() {
        val dir = pasta()
        try {
            val arq = json(dir, "${xt.id}.canais.json", PlayerDados.canaisParaJson(canais(300, xtream = true), xt))
            val doJson = PlayerCarga.canaisDoArquivo(arq, xt)
            // a cópia é gravada em segundo plano depois da 1ª leitura
            val bin = CatalogBin.arquivo(arq)
            val limite = System.currentTimeMillis() + 10_000
            while (CatalogBin.lerCanais(arq) == null && System.currentTimeMillis() < limite) Thread.sleep(20)
            assertTrue("cópia gravada", bin.isFile)
            assertEquals(doJson, PlayerCarga.canaisDoArquivo(arq, xt))
            // JSON novo (download): a cópia velha deixa de valer e a leitura volta a ser a do JSON
            val marcaVelha = CatalogBin.marca(arq)
            arq.writeText(PlayerDados.canaisParaJson(canais(10, xtream = true), xt))
            arq.setLastModified(marcaVelha.second + 5_000)
            assertNull(CatalogBin.lerCanais(arq))
            assertEquals(10, PlayerCarga.canaisDoArquivo(arq, xt).size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun copiaLeMaisRapidoQueOJson() {
        val dir = pasta()
        try {
            val arq = json(dir, "${m3u.id}.canais.json", PlayerDados.canaisParaJson(canais(20_000, xtream = false), m3u))
            CatalogBin.gravarCanais(arq, CatalogBin.marca(arq), PlayerDados.guardadosDeArray(org.json.JSONArray(arq.readText())))
            fun pelaCopia() = PlayerDados.canaisDeGuardados(CatalogBin.lerCanais(arq)!!, m3u)
            fun peloJson() = PlayerDados.canaisDeJson(arq.readText(), m3u)
            repeat(2) { peloJson(); pelaCopia() }   // aquece o JIT
            val t0 = System.nanoTime(); peloJson(); val tJson = System.nanoTime() - t0
            val t1 = System.nanoTime(); pelaCopia(); val tBin = System.nanoTime() - t1
            println("20.000 canais: JSON ${tJson / 1_000_000} ms, cópia ${tBin / 1_000_000} ms")
            assertTrue("cópia ${tBin / 1_000_000} ms não é mais rápida que o JSON ${tJson / 1_000_000} ms", tBin < tJson)
        } finally { dir.deleteRecursively() }
    }
}
