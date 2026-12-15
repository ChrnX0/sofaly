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

    @Test fun copiaLeMaisRapidoQueOJson() {
        val dir = pasta()
        try {
            val arq = json(dir, "${m3u.id}.canais.json", PlayerDados.canaisParaJson(canais(20_000, xtream = false), m3u))
            CatalogBin.gravarCanais(arq, CatalogBin.marca(arq), PlayerDados.guardadosDeArray(org.json.JSONArray(arq.readText())))
            // Compara só a parte que muda: ler a cópia × ler e converter o JSON. A regra comum
            // (canaisDeGuardados) é igual nos dois caminhos e no PC do CI encobria a diferença (teste instável).
            fun pelaCopia() = CatalogBin.lerCanais(arq)!!
            fun peloJson() = PlayerDados.guardadosDeArray(org.json.JSONArray(arq.readText()))
            repeat(2) { peloJson(); pelaCopia() }   // aquece o JIT
            fun melhor(f: () -> Any) = (1..5).minOf { val t = System.nanoTime(); f(); System.nanoTime() - t }
            val tJson = melhor(::peloJson); val tBin = melhor(::pelaCopia)
            println("20.000 canais: JSON ${tJson / 1_000_000} ms, cópia ${tBin / 1_000_000} ms")
            assertTrue("cópia ${tBin / 1_000_000} ms não é mais rápida que o JSON ${tJson / 1_000_000} ms", tBin < tJson)
        } finally { dir.deleteRecursively() }
    }

    // ---- guia já limpo (15/12/2026): a abertura pula SharedGuideId.clean só quando dá a mesma lista

    /** 5 maratonas de nomes diferentes com o id da TV Cultura, fora do grupo do dono: limpar tira o guia delas. */
    private fun comGuiaRepetido(donoUrl: String = "http://video.invalid/dono.ts"): List<Canal> =
        listOf(Canal("dono", "TV Cultura HD", 1, "Abertos", url = donoUrl, guiaId = "TVCultura.br")) +
            listOf("EPTV Campinas", "RBS TV Porto Alegre", "NSC TV Floripa").mapIndexed { i, n ->
                Canal("a$i", n, 2 + i, "Abertos", url = "http://video.invalid/a$i.ts", guiaId = "TVCultura.br")   // no grupo do dono: ficam
            } +
            List(5) { i -> Canal("m$i", "DC 24 Horas Herói $i", 10 + i, "Maratonas", url = "http://video.invalid/m$i.ts", guiaId = "TVCultura.br") } +
            canais(50, xtream = false)

    private fun gravaELe(fonte: FonteTv, lista: List<Canal>, conferir: (File, CatalogBin.Canais) -> Unit) {
        val dir = pasta()
        try {
            val arq = json(dir, "${fonte.id}.canais.json", PlayerDados.canaisParaJson(lista, fonte))
            assertTrue(CatalogBin.gravarCanais(arq, CatalogBin.marca(arq), PlayerDados.guardadosDeArray(org.json.JSONArray(arq.readText()))))
            val lida = CatalogBin.lerCanaisComGuia(arq)!!
            assertEquals("pela cópia (com ou sem pular a limpeza) igual ao JSON", PlayerDados.canaisDeJson(arq.readText(), fonte),
                PlayerDados.canaisDeGuardados(lida.guardados, fonte, guiaLimpo = lida.guiaLimpo))
            conferir(arq, lida)
        } finally { dir.deleteRecursively() }
    }

    @Test fun listaBaixadaJaLimpaGanhaAMarca() =
        // o download limpa antes de gravar (Xtream.lerCanais, M3u.ler): é a lista que fica no disco
        gravaELe(m3u, SharedGuideId.clean(comGuiaRepetido())) { _, lida -> assertTrue("marcada como limpa", lida.guiaLimpo) }

    @Test fun listaSujaNaoGanhaAMarcaEContinuaLimpandoNaAbertura() =
        gravaELe(m3u, comGuiaRepetido()) { _, lida ->
            assertEquals(false, lida.guiaLimpo)
            val canais = PlayerDados.canaisDeGuardados(lida.guardados, m3u, guiaLimpo = lida.guiaLimpo)
            assertEquals("a maratona perdeu o guia", "", canais.first { it.id == "m0" }.guiaId)
        }

    @Test fun canalQueFicaDeForaNaLeituraFazLimparDeNovo() {
        // O dono tem endereço não aceito (rtmp) e fica de fora na leitura. Limpa COM ele, a lista guarda o id nas 3 afiliadas
        // do grupo dele; sem ele, as 3 (famílias diferentes, nenhum dono) perdem o guia: a marca não pode pular isso.
        val lista = SharedGuideId.clean(comGuiaRepetido(donoUrl = "rtmp://video.invalid/dono"))
        gravaELe(m3u, lista) { _, lida ->
            assertTrue(lida.guiaLimpo)
            val canais = PlayerDados.canaisDeGuardados(lida.guardados, m3u, guiaLimpo = true)
            assertTrue("dono fora da lista", canais.none { it.id == "dono" })
            assertEquals("na lista guardada a afiliada tinha o guia", "TVCultura.br", lida.guardados.first { it.id == "a0" }.guia)
            assertEquals("limpou de novo sem o dono", "", canais.first { it.id == "a0" }.guiaId)
        }
    }

    @Test fun copiaSemMarcaDeVersaoAntigaContinuaValendo() {
        // A cópia de antes desta marca (tipo CANAIS) ainda é lida, só sem pular a limpeza.
        val dir = pasta()
        try {
            val arq = json(dir, "${xt.id}.canais.json", PlayerDados.canaisParaJson(canais(100, xtream = true), xt))
            val guardados = PlayerDados.guardadosDeArray(org.json.JSONArray(arq.readText()))
            assertTrue(CatalogBin.gravarCanais(arq, CatalogBin.marca(arq), guardados, guiaLimpo = false))
            val lida = CatalogBin.lerCanaisComGuia(arq)!!
            assertEquals(false, lida.guiaLimpo)
            assertEquals(guardados, lida.guardados)
            assertEquals(guardados, CatalogBin.lerCanais(arq))
        } finally { dir.deleteRecursively() }
    }
}
