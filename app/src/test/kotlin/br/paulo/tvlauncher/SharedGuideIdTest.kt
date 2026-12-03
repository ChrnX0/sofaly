package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.FonteTv
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.Guia
import br.paulo.tvlauncher.player.M3u
import br.paulo.tvlauncher.player.PlayerDados
import br.paulo.tvlauncher.player.Programa
import br.paulo.tvlauncher.player.SharedGuideId
import br.paulo.tvlauncher.player.Xtream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guia repetido (03/12/2026): 5 canais DC diferentes mostravam o mesmo programa infantil ("Recreio do Jacarelvis")
 * porque o provedor deu a todos o mesmo epg_channel_id / tvg-id, que é o da TV Cultura. Dados inventados.
 */
class SharedGuideIdTest {
    private val m3u = PlayerDados.criar("a1", "Casa", FonteTv.TIPO_M3U, "http://exemplo.invalid/lista.m3u").getOrThrow()
    private val xt = PlayerDados.criar("b2", "", FonteTv.TIPO_XTREAM, "servidor.invalid:8080", "ana", "s").getOrThrow()

    private val dc = listOf("Dc Comics 24 Horas", "DC 24 Horas Batman", "DC 24 Horas Superman", "DC 24 Horas Liga da Justiça",
        "DC 24 Horas Flash")
    private val guia = Guia(listOf(Programa("TVCultura.br", 0, 3_600_000, "Recreio do Jacarelvis")))

    /** O que a linha da lista mostra (PlayerListaTela): o programa de agora pelo guiaId. */
    private fun agora(guiaId: String) = guiaId.takeIf { it.isNotEmpty() }?.let { guia.agora(it, 1_000) }?.titulo

    private fun listaM3u(): String = buildString {
        append("#EXTM3U\n")
        dc.forEachIndexed { i, n -> append("#EXTINF:-1 tvg-id=\"TVCultura.br\" group-title=\"24 HORAS\",$n\nhttp://exemplo.invalid/dc$i.ts\n") }
        append("#EXTINF:-1 tvg-id=\"TVCultura.br\" group-title=\"ABERTOS\",TV Cultura HD\nhttp://exemplo.invalid/cultura.ts\n")
    }

    private fun jsonXtream(): String = JSONArray().apply {
        dc.forEachIndexed { i, n ->
            put(JSONObject().put("num", i + 1).put("name", n).put("stream_id", 100 + i).put("epg_channel_id", "TVCultura.br").put("category_id", "24"))
        }
        put(JSONObject().put("num", 9).put("name", "TV Cultura HD").put("stream_id", 200).put("epg_channel_id", "TVCultura.br").put("category_id", "1"))
    }.toString()

    private val categorias = listOf(Xtream.Categoria("24", "24 HORAS"), Xtream.Categoria("1", "ABERTOS"))

    @Test fun m3uCincoCanaisDcFicamSemOGuiaDaCultura() {
        val canais = M3u.ler(listaM3u())
        // Ids (favoritos, bloqueios, recentes) iguais aos de antes: o tvg-id continua sendo o id, com #2, #3...
        assertEquals(listOf("TVCultura.br", "TVCultura.br#2", "TVCultura.br#3", "TVCultura.br#4", "TVCultura.br#5", "TVCultura.br#6"),
            canais.map { it.id })
        for (c in canais.take(5)) {
            assertEquals(c.nome, "", c.guiaId)
            assertNull(c.nome, agora(c.guiaId))
        }
        assertEquals("Recreio do Jacarelvis", agora(canais.last().guiaId))
        assertEquals(List(5) { "TVCultura.br" } + "", canais.map { it.droppedGuideId })
    }

    @Test fun xtreamCincoCanaisDcFicamSemOGuiaDaCultura() {
        val canais = Xtream.lerCanais(jsonXtream(), xt.xtream!!, categorias)
        assertEquals(listOf("x100", "x101", "x102", "x103", "x104", "x200"), canais.map { it.id })
        for (c in canais.take(5)) assertNull(c.nome, agora(c.guiaId))
        assertEquals("TVCultura.br", canais.last().guiaId)
    }

    /** Cache gravado antes da correção (válido por até 12 h) ainda tem o id repetido: a leitura limpa também. */
    @Test fun cacheAntigoTambemLimpa() {
        fun json(grupo: (Int) -> String) = JSONArray().apply {
            (dc + "TV Cultura HD").forEachIndexed { i, n ->
                put(JSONObject().put("id", "x${100 + i}").put("nome", n).put("n", i + 1).put("g", grupo(i)).put("logo", "")
                    .put("url", "http://exemplo.invalid/$i.ts").put("guia", "TVCultura.br").put("ua", "").put("arq", 0))
            }
        }.toString()
        val doXtream = PlayerDados.canaisDeJson(json { if (it < 5) "24 HORAS" else "ABERTOS" }, xt)
        assertEquals(List(5) { "" } + "TVCultura.br", doXtream.map { it.guiaId })
        assertEquals((0..5).map { "x${100 + it}" }, doXtream.map { it.id })
    }

    /** Cache M3U de antes do id estável (id = URL): o id é refeito com o tvg-id ORIGINAL, e só depois o guia é limpo. */
    @Test fun cacheM3uComIdDeUrlRefazIdAntesDeLimpar() {
        val json = JSONArray().apply {
            (dc + "TV Cultura HD").forEachIndexed { i, n ->
                put(JSONObject().put("id", "http://exemplo.invalid/$i.ts").put("nome", n).put("n", i + 1)
                    .put("g", if (i < 5) "24 HORAS" else "ABERTOS").put("logo", "").put("url", "http://exemplo.invalid/$i.ts")
                    .put("guia", "TVCultura.br").put("ua", "").put("arq", 0))
            }
        }.toString()
        val lidos = PlayerDados.canaisDeJson(json, m3u)
        assertEquals("TVCultura.br", lidos[0].id)   // o mesmo id que M3u.ler daria (tvg-id), não "n:..." do nome
        assertEquals(List(5) { "" } + "TVCultura.br", lidos.map { it.guiaId })
    }

    private fun c(id: String, nome: String, guia: String, grupo: String = "") =
        Canal(id = id, nome = nome, numero = 0, grupo = grupo, url = "http://exemplo.invalid/$id.ts", guiaId = guia)

    @Test fun semDonoNoGrupoTodosOsDcPerdem() {
        val lista = dc.mapIndexed { i, n -> c("x$i", n, "TVCultura.br", "Infantil 24h") } + c("x9", "TV Cultura HD", "TVCultura.br", "Abertos")
        val limpos = SharedGuideId.clean(lista)
        assertEquals(List(5) { "" } + "TVCultura.br", limpos.map { it.guiaId })
        assertEquals(lista.map { it.id }, limpos.map { it.id })   // ids (favoritos) intocados
    }

    /** Id só de número, sem dono possível: 3+ famílias = id de enfeite, todas perdem. */
    @Test fun idNumericoSemDonoTodosPerdem() {
        val lista = dc.mapIndexed { i, n -> c("x$i", n, "12345", "24 HORAS") }
        assertTrue(SharedGuideId.clean(lista).all { it.guiaId.isEmpty() && it.droppedGuideId == "12345" })
    }

    @Test fun variantesEParesContinuamComOGuia() {
        val lista = listOf(
            c("a", "Globo SP HD", "GloboSP.br"), c("b", "Globo SP SD", "GloboSP.br"), c("c", "Globo SP FHD", "GloboSP.br"),
            c("e", "Warner", "Warner.br"), c("f", "Warner +1", "Warner.br"),
            c("g", "Canal Um", "12345"), c("h", "Canal Dois", "12345"))   // 2 famílias com o mesmo id: confiável
        assertEquals(lista, SharedGuideId.clean(lista))
    }

    /** Regionais da Globo com "Globo" no nome casam com "Globo.br": ficam, mesmo sendo 3+ famílias. */
    @Test fun regionaisComONomeDaRedeFicam() {
        val lista = listOf(c("a", "Globo SP", "Globo.br", "Globo"), c("b", "Globo RJ", "Globo.br", "Regionais"),
            c("c", "Globo MG", "Globo.br", "Outro"), c("d", "Globo Nordeste", "Globo.br", "Outro"))
        assertEquals(lista, SharedGuideId.clean(lista))
    }

    /** Afiliada sem "Globo" no nome, no MESMO grupo de um dono: fica com a grade da rede (quase certa). */
    @Test fun afiliadaNoGrupoDoDonoFica() {
        val lista = listOf(c("a", "Globo SP", "Globo.br", "Abertos"), c("b", "EPTV Campinas", "Globo.br", " ABERTOS "),
            c("c", "RBS TV POA", "Globo.br", "Abertos"), c("d", "TV Anhanguera", "Globo.br", "Abertos"))
        assertEquals(lista, SharedGuideId.clean(lista))
    }

    /**
     * Troca consciente (documentada em SharedGuideId): afiliada sem o nome da rede e num grupo sem nenhum dono perde o
     * guia que antes era quase certo. O display-name do XMLTV ("TV Globo") também não casaria com "RBS TV".
     */
    @Test fun afiliadaForaDoGrupoDoDonoPerdeOGuia() {
        val lista = listOf(c("a", "Globo SP", "Globo.br", "Abertos"), c("b", "EPTV Campinas", "Globo.br", "Regionais"),
            c("c", "RBS TV POA", "Globo.br", "Regionais"), c("d", "TV Anhanguera", "Globo.br", "Regionais"))
        assertEquals(listOf("Globo.br", "", "", ""), SharedGuideId.clean(lista).map { it.guiaId })
    }

    /** O outro lado da troca: maratona que o provedor pôs no grupo do dono continua com o guia errado (como antes). */
    @Test fun maratonaNoGrupoDoDonoNaoEPega() {
        val lista = dc.mapIndexed { i, n -> c("x$i", n, "TVCultura.br", "Abertos") } + c("x9", "TV Cultura HD", "TVCultura.br", "Abertos")
        assertEquals(lista, SharedGuideId.clean(lista))
    }

    @Test fun nomeCasaComOId() {
        assertTrue(SharedGuideId.nameMatches("TVCultura.br", "TV Cultura HD"))
        assertTrue(SharedGuideId.nameMatches("Globo.br", "Globo RJ"))
        assertTrue(SharedGuideId.nameMatches("GloboSP.br", "Globo HD (SP)"))
        assertFalse(SharedGuideId.nameMatches("TVCultura.br", "DC 24 Horas Batman"))
        assertFalse(SharedGuideId.nameMatches("12345", "Canal 12345"))
        assertFalse(SharedGuideId.nameMatches("Globo.br", "EPTV Campinas"))
        assertFalse(SharedGuideId.nameMatches("tv", "TV Cultura"))   // curto demais para dizer de quem é
    }

    /** Limpar duas vezes dá o mesmo (o cache já limpo é lido e limpo de novo). */
    @Test fun limparDuasVezesNaoMuda() {
        val uma = SharedGuideId.clean(dc.mapIndexed { i, n -> c("x$i", n, "TVCultura.br", "24h") } + c("x9", "TV Cultura HD", "TVCultura.br", "Abertos"))
        assertEquals(uma, SharedGuideId.clean(uma))
    }

    /** O id descartado vai e volta pelo cache: sem isso o guia curto do servidor voltaria depois da 1ª carga. */
    @Test fun cacheGuardaOIdDescartado() {
        val canais = Xtream.lerCanais(jsonXtream(), xt.xtream!!, categorias)
        val volta = PlayerDados.canaisDeJson(PlayerDados.canaisParaJson(canais, xt), xt)
        assertEquals(canais, volta)
        assertEquals("TVCultura.br", volta[0].droppedGuideId)
        val doM3u = M3u.ler(listaM3u())
        assertEquals(doM3u, PlayerDados.canaisDeJson(PlayerDados.canaisParaJson(doM3u, m3u), m3u))
    }

    /** Canal que perdeu o id não pede o guia curto (get_short_epg resolve pelo mesmo epg_channel_id ruim). */
    @Test fun canalDescartadoNaoPedeGuiaCurto() {
        val canais = Xtream.lerCanais(jsonXtream(), xt.xtream!!, categorias)
        for (ch in canais.take(5)) assertFalse(ch.nome, SharedGuideId.allowsShortGuide(ch))
        assertTrue(SharedGuideId.allowsShortGuide(canais.last()))
        assertTrue(SharedGuideId.allowsShortGuide(c("z", "Sem Guia", "")))   // canal sem id nenhum segue com o guia curto
        // E o player usa a regra antes de pedir: a linha fica entre o "doGuia" e o pedirGuiaCurto.
        val fonte = CodeSource.file("PlayerShortGuide.kt").readText()
        val corpo = fonte.substringAfter("internal fun PlayerActivity.programasDe(").substringBefore("internal fun PlayerActivity.pedirGuiaCurto(")
        assertTrue(corpo, corpo.indexOf("SharedGuideId.allowsShortGuide(c)") in 0 until corpo.indexOf("pedirGuiaCurto(c, agora)"))
    }
}
