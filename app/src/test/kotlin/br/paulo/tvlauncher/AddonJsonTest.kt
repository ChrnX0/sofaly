package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.AddonsProtocolo
import br.paulo.tvlauncher.player.AddonsProtocolo.CatalogoDecl
import br.paulo.tvlauncher.player.AddonsProtocolo.Ficha
import br.paulo.tvlauncher.player.AddonsProtocolo.Fonte
import br.paulo.tvlauncher.player.AddonsProtocolo.Item
import br.paulo.tvlauncher.player.AddonsProtocolo.Legenda
import br.paulo.tvlauncher.player.AddonsProtocolo.Leitura
import br.paulo.tvlauncher.player.AddonsProtocolo.Manifesto
import br.paulo.tvlauncher.player.AddonsProtocolo.Motivo
import br.paulo.tvlauncher.player.AddonsProtocolo.Recurso
import br.paulo.tvlauncher.player.AddonsProtocolo.Video
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada dos add-ons do Stremio (AddonModels, refatoração G, 02/12/2026): a mesma saída do leitor antigo
 * (JSONObject campo a campo, copiado aqui como [Antigo]) nas respostas de exemplo de resources/stremio (no formato do
 * protocolo, com itens tortos como os add-ons de terceiros mandam) e nelas com cada campo usado trocado por um tipo
 * errado, apagado ou null. Diferença de propósito, testada à parte: null num campo de texto é vazio (antes, o texto
 * "null": add-on com id "null", tipo "null" na lista, ano "null", cabeçalho com valor "null").
 */
class AddonJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/stremio/$n")!!.readText()

    /** O leitor de antes, sem mudar uma linha (AddonsProtocolo.kt até 02/12/2026). */
    private object Antigo {
        private fun lista(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }

        fun lerManifesto(texto: String): Leitura {
            val o = runCatching { JSONObject(texto) }.getOrNull() ?: return Leitura.Recusado(Motivo.INVALIDO)
            val id = o.optString("id"); val nome = o.optString("name")
            if (id.isBlank() || nome.isBlank()) return Leitura.Recusado(Motivo.INVALIDO)
            val bh = o.optJSONObject("behaviorHints")
            if (bh?.optBoolean("p2p") == true) return Leitura.Recusado(Motivo.P2P)
            if (bh?.optBoolean("adult") == true) return Leitura.Recusado(Motivo.ADULTO)
            if (bh?.optBoolean("configurationRequired") == true) return Leitura.Recusado(Motivo.PRECISA_CONFIGURAR)
            val tipos = lista(o.optJSONArray("types"))
            val prefixos = o.optJSONArray("idPrefixes")?.let { lista(it) }
            val rs = o.optJSONArray("resources") ?: JSONArray()
            val recursos = (0 until rs.length()).mapNotNull { i ->
                when (val r = rs.opt(i)) {
                    is String -> Recurso(r, null, null)
                    is JSONObject -> r.optString("name").takeIf { it.isNotBlank() }?.let {
                        Recurso(it, r.optJSONArray("types")?.let(::lista), r.optJSONArray("idPrefixes")?.let(::lista))
                    }
                    else -> null
                }
            }
            val cs = o.optJSONArray("catalogs") ?: JSONArray()
            val catalogos = (0 until cs.length()).mapNotNull { i ->
                val c = cs.optJSONObject(i) ?: return@mapNotNull null
                val t = c.optString("type"); val cid = c.optString("id")
                if (t.isBlank() || cid.isBlank()) return@mapNotNull null
                val ex = c.optJSONArray("extra")
                val nomesEx = ArrayList<String>(); val obrig = ArrayList<String>(); var generos = emptyList<String>()
                if (ex != null) for (j in 0 until ex.length()) {
                    val e = ex.optJSONObject(j) ?: continue
                    val n = e.optString("name").takeIf { it.isNotBlank() } ?: continue
                    nomesEx += n
                    if (e.optBoolean("isRequired")) obrig += n
                    if (n == "genre") generos = lista(e.optJSONArray("options"))
                }
                // Formato antigo: extraSupported / extraRequired.
                nomesEx += lista(c.optJSONArray("extraSupported")).filter { it !in nomesEx }
                obrig += lista(c.optJSONArray("extraRequired")).filter { it !in obrig }
                CatalogoDecl(t, cid, c.optString("name").ifBlank { cid }, nomesEx, obrig, generos)
            }
            val m = Manifesto(id, o.optString("version"), nome, o.optString("description"), o.optString("logo"), tipos, prefixos,
                recursos, catalogos, p2p = false, adulto = false, configuracaoObrigatoria = false)
            // Só eventos (player/library) ou nada que a Sofaly use: não instala.
            // Na reserva da Play (PlayPolicy.Power.ADDON_STREAMS) um add-on só de `stream` também não tem o que fazer.
            if (AddonsProtocolo.recursosUteis(BuildConfig.PLAY).none { m.tem(it) }) return Leitura.Recusado(Motivo.SEM_RECURSO_UTIL)
            return Leitura.Ok(m)
        }

        // ---------------------------------------------------------------- catálogo e ficha

        private fun item(o: JSONObject, tipoPadrao: String): Item? {
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
            val nome = o.optString("name").takeIf { it.isNotBlank() } ?: return null
            return Item(id, o.optString("type").ifBlank { tipoPadrao }, nome, httpOuVazio(o.optString("poster")),
                httpOuVazio(o.optString("background")), o.optString("releaseInfo").ifBlank { o.opt("year")?.toString().orEmpty() },
                o.optString("description"), o.optString("imdbRating").takeIf { it != "null" }.orEmpty(), lista(o.optJSONArray("genres")))
        }

        private fun httpOuVazio(u: String?): String = u?.takeIf { it.startsWith("https://") || it.startsWith("http://") }.orEmpty()

        fun lerCatalogo(texto: String, tipo: String): List<Item> {
            val a = runCatching { JSONObject(texto).optJSONArray("metas") }.getOrNull() ?: return emptyList()
            return (0 until minOf(a.length(), AddonsProtocolo.MAX_ITENS_CATALOGO)).mapNotNull { a.optJSONObject(it)?.let { o -> item(o, tipo) } }
                .distinctBy { it.id }
        }

        fun lerFicha(texto: String, tipo: String): Ficha? {
            val o = runCatching { JSONObject(texto).optJSONObject("meta") }.getOrNull() ?: return null
            val it = item(o, tipo) ?: return null
            val vs = o.optJSONArray("videos")
            val videos = if (vs == null) emptyList() else (0 until vs.length()).mapNotNull { i ->
                val v = vs.optJSONObject(i) ?: return@mapNotNull null
                val vid = v.optString("id").takeIf { s -> s.isNotBlank() } ?: return@mapNotNull null
                Video(vid, v.optString("title").ifBlank { v.optString("name") }, v.optInt("season", v.optInt("seasonNumber", 0)),
                    v.optInt("episode", v.optInt("number", 0)), v.optString("released"), v.optString("overview"),
                    httpOuVazio(v.optString("thumbnail")))
            }.sortedWith(compareBy({ if (it.temporada == 0) Int.MAX_VALUE else it.temporada }, { it.episodio }))
            return Ficha(it, videos, o.optString("runtime"))
        }

        // ---------------------------------------------------------------- fontes e legendas

        /**
         * Fontes tocáveis: só `url` http(s). Tudo o mais (infoHash, nzbUrl, ytId, externalUrl, arquivos) fica de fora. Os
         * cabeçalhos de `behaviorHints.proxyHeaders.request` seguem (alguns servidores pedem User-Agent).
         */
        fun lerFontes(texto: String): List<Fonte> {
            val a = runCatching { JSONObject(texto).optJSONArray("streams") }.getOrNull() ?: return emptyList()
            val saida = ArrayList<Fonte>()
            for (i in 0 until a.length()) {
                val s = a.optJSONObject(i) ?: continue
                if (s.has("infoHash") || s.has("nzbUrl")) continue
                val u = s.optString("url")
                if (!(u.startsWith("https://") || u.startsWith("http://"))) continue
                val bh = s.optJSONObject("behaviorHints")
                val req = bh?.optJSONObject("proxyHeaders")?.optJSONObject("request")
                val cab = HashMap<String, String>()
                req?.keys()?.forEach { k -> req.optString(k).takeIf { it.isNotEmpty() && AddonsProtocolo.cabecalhoPermitido(k) }?.let { cab[k] = it } }
                saida += Fonte(u, s.optString("name").ifBlank { s.optString("title").lineSequence().firstOrNull().orEmpty() },
                    s.optString("description").ifBlank { s.optString("title") }, cab, bh?.optString("bingeGroup").orEmpty(),
                    bh?.optString("filename").orEmpty())
                if (saida.size >= AddonsProtocolo.MAX_FONTES) break
            }
            return saida.distinctBy { it.url }
        }

        fun lerLegendas(texto: String): List<Legenda> {
            val a = runCatching { JSONObject(texto).optJSONArray("subtitles") }.getOrNull() ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val s = a.optJSONObject(i) ?: return@mapNotNull null
                val u = s.optString("url").takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return@mapNotNull null
                Legenda(u, s.optString("lang"), s.optString("id"))
            }.distinctBy { it.url }
        }
    }

    @Test fun respostasDeExemplo() {
        val m = (AddonsProtocolo.lerManifesto(recurso("manifest.json")) as Leitura.Ok).m
        assertEquals(listOf("catalog", "meta", "stream"), m.recursos.map { it.nome })
        assertEquals(listOf("movie", "series"), m.tipos)
        assertEquals(listOf(CatalogoDecl("movie", "top", "Populares", listOf("genre", "search", "skip", "year"), listOf("search", "genre"),
            listOf("Action", "Drama")), CatalogoDecl("series", "top", "top", listOf("search"), listOf("search"), emptyList())), m.catalogos)
        assertEquals(Leitura.Recusado(Motivo.P2P), AddonsProtocolo.lerManifesto(recurso("manifest-p2p.json")))
        val cat = AddonsProtocolo.lerCatalogo(recurso("catalog.json"), "movie")
        assertEquals(listOf("tt1160419", "tt15239678", "tt0087182"), cat.map { it.id })
        assertEquals(listOf("2021", "2024", "1984"), cat.map { it.ano })
        val f = AddonsProtocolo.lerFicha(recurso("meta-series.json"), "series")!!
        assertEquals(listOf("tt0903747:1:1", "tt0903747:1:2", "tt0903747:2:1", "tt0903747:0:1"), f.videos.map { it.id })
        val fontes = AddonsProtocolo.lerFontes(recurso("streams.json"))
        assertEquals(2, fontes.size)
        assertEquals(mapOf("User-Agent" to "Mozilla/5.0", "Referer" to "https://exemplo.invalid/", "Origin" to "7"), fontes[0].cabecalhos)
        assertEquals("Só título", fontes[1].nome)
        assertEquals(2, AddonsProtocolo.lerLegendas(recurso("subtitles.json")).size)
        for (n in listOf("manifest.json", "manifest-p2p.json", "catalog.json", "meta-series.json", "streams.json", "subtitles.json"))
            mesmaSaida(n, recurso(n))
    }

    private fun mesmaSaida(caso: String, json: String) {
        assertEquals(caso, Antigo.lerManifesto(json), AddonsProtocolo.lerManifesto(json))
        for (t in listOf("movie", "series")) {
            assertEquals("$caso $t", Antigo.lerCatalogo(json, t), AddonsProtocolo.lerCatalogo(json, t))
            assertEquals("$caso $t", Antigo.lerFicha(json, t), AddonsProtocolo.lerFicha(json, t))
        }
        assertEquals(caso, Antigo.lerFontes(json), AddonsProtocolo.lerFontes(json))
        assertEquals(caso, Antigo.lerLegendas(json), AddonsProtocolo.lerLegendas(json))
    }

    /** Valores do tipo errado; "sumir" apaga o campo. */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", " 77 ", "true", "FALSE", "movie", "series", "catalog",
        "genre", "https://exemplo.invalid/a", "http://exemplo.invalid/a", "ftp://a", "tt1", 7, 0, -1, 2.9, 1e3, 2021, true, false,
        JSONObject().put("a", 1), JSONObject().put("name", "meta"), JSONArray().put(1).put("b"), JSONArray().put("stream"),
        JSONArray().put(JSONObject().put("name", "genre")), JSONArray(), JSONObject(), "sumir")

    /** Campos de texto (e itens de listas de texto): o null deles é a diferença de propósito (no teste dela). */
    private val textos = setOf("id", "name", "version", "description", "logo", "type", "poster", "background", "releaseInfo", "year",
        "imdbRating", "title", "released", "overview", "thumbnail", "runtime", "url", "lang", "bingeGroup", "filename", "User-Agent", "Referer",
        "Origin", "Cookie", "*")

    private fun trocar(raiz: Any, caminho: List<String>, v: Any) {
        val passo = caminho.first(); val resto = caminho.drop(1)
        when (raiz) {
            is JSONObject -> {
                val chaves = if (passo == "*") raiz.keys().asSequence().toList() else listOf(passo)
                for (k in chaves) {
                    if (resto.isEmpty()) { if (v == "sumir") raiz.remove(k) else raiz.put(k, v) }
                    else raiz.opt(k)?.let { trocar(it, resto, v) }
                }
            }
            is JSONArray -> {
                val idx = if (passo == "*") (0 until raiz.length()).toList() else listOf(passo.toInt())
                for (i in idx) {
                    if (i >= raiz.length()) continue
                    if (resto.isEmpty()) { if (v == "sumir") raiz.put(i, JSONObject.NULL) else raiz.put(i, v) } else trocar(raiz.get(i), resto, v)
                }
            }
        }
    }

    private fun partes(c: String) = c.replace("[", ".").replace("]", "").split('.').filter { it.isNotEmpty() }

    /** Itens de listas de texto: sumir (vira null no lugar) e null são a diferença de propósito. */
    private val listasDeTexto = setOf("types", "idPrefixes", "options", "extraSupported", "extraRequired", "genres", "resources")

    private fun variantes(json: String, caminhos: List<String>): Sequence<Pair<String, String>> = sequence {
        for (c in caminhos) {
            val p = partes(c)
            val itemDeTexto = p.size >= 2 && p.last().let { it == "*" || it.all(Char::isDigit) } && p[p.size - 2] in listasDeTexto
            val texto = p.last() in textos || itemDeTexto
            for (v in tortos.filter { !(itemDeTexto && it == "sumir") } + if (texto) emptyList() else listOf(JSONObject.NULL)) {
                val o = JSONObject(json); trocar(o, p, v)
                yield("$c=$v" to o.toString())
            }
        }
    }

    @Test fun tortosDaoAMesmaSaida() {
        val porArquivo = mapOf(
            "manifest.json" to listOf("id", "name", "version", "description", "logo", "types", "types[0]", "types[*]", "idPrefixes",
                "idPrefixes[1]", "resources", "resources[0]", "resources[1]", "resources[*]", "resources[1].name", "resources[1].types",
                "resources[1].types[0]", "resources[1].idPrefixes", "resources[2].types", "catalogs", "catalogs[0]", "catalogs[*].type",
                "catalogs[0].id", "catalogs[*].name", "catalogs[0].extra", "catalogs[0].extra[0]", "catalogs[0].extra[*].name",
                "catalogs[0].extra[0].name", "catalogs[0].extra[*].isRequired", "catalogs[0].extra[1].isRequired", "catalogs[0].extra[0].options",
                "catalogs[0].extra[0].options[1]", "catalogs[0].extraSupported", "catalogs[0].extraSupported[0]", "catalogs[0].extraRequired",
                "behaviorHints", "behaviorHints.configurationRequired", "behaviorHints.p2p", "behaviorHints.adult"),
            "manifest-p2p.json" to listOf("behaviorHints", "behaviorHints.p2p", "behaviorHints.adult", "resources", "resources[0]"),
            "catalog.json" to listOf("metas", "metas[0]", "metas[*].id", "metas[0].id", "metas[*].name", "metas[1].name", "metas[*].type",
                "metas[0].poster", "metas[*].background", "metas[*].releaseInfo", "metas[0].releaseInfo", "metas[*].year", "metas[1].year",
                "metas[*].description", "metas[*].imdbRating", "metas[0].imdbRating", "metas[0].genres", "metas[0].genres[0]"),
            "meta-series.json" to listOf("meta", "meta.id", "meta.name", "meta.runtime", "meta.videos", "meta.videos[0]", "meta.videos[*].id",
                "meta.videos[0].id", "meta.videos[*].title", "meta.videos[1].name", "meta.videos[*].season", "meta.videos[3].seasonNumber",
                "meta.videos[*].episode", "meta.videos[1].number", "meta.videos[*].released", "meta.videos[*].overview", "meta.videos[*].thumbnail"),
            "streams.json" to listOf("streams", "streams[0]", "streams[*].url", "streams[0].url", "streams[*].name", "streams[1].title",
                "streams[0].title", "streams[*].description", "streams[*].infoHash", "streams[2].infoHash", "streams[3].nzbUrl",
                "streams[*].behaviorHints", "streams[0].behaviorHints.bingeGroup", "streams[0].behaviorHints.filename",
                "streams[0].behaviorHints.proxyHeaders", "streams[0].behaviorHints.proxyHeaders.request",
                "streams[0].behaviorHints.proxyHeaders.request.User-Agent", "streams[0].behaviorHints.proxyHeaders.request.Origin"),
            "subtitles.json" to listOf("subtitles", "subtitles[0]", "subtitles[*].url", "subtitles[0].url", "subtitles[*].lang", "subtitles[*].id"),
        )
        var n = 0
        for ((arq, caminhos) in porArquivo) for ((caso, json) in variantes(recurso(arq), caminhos)) { mesmaSaida("$arq $caso", json); n++ }
        assertTrue(n > 3000)
        for (t in listOf("", "{", "[]", "[1]", "null", "7", "\"x\"", "{}", """{"metas":{}}""", """{"meta":[]}""", """{"streams":"x"}""",
                """{"subtitles":[null]}""", """{"id":"a","name":"b","resources":{}}""")) mesmaSaida(t, t)
    }

    @Test fun nullDeTextoViraVazioDePropósito() {
        // Antes (org.json do Android): id "null" passava, "null" entrava nos tipos e virava ano, cabeçalho e nome de vídeo.
        assertEquals(Leitura.Recusado(Motivo.INVALIDO), AddonsProtocolo.lerManifesto("""{"id":null,"name":"X","resources":["catalog"]}"""))
        val m = (AddonsProtocolo.lerManifesto("""{"id":"a","name":"A","types":[null,"movie"],"resources":["catalog"],
            "catalogs":[{"type":"movie","id":"top","name":null}]}""") as Leitura.Ok).m
        assertEquals(listOf("movie"), m.tipos)
        assertEquals("top", m.catalogos.single().nome)
        assertEquals("", AddonsProtocolo.lerCatalogo("""{"metas":[{"id":"t","name":"N","year":null}]}""", "movie").single().ano)
        assertEquals(emptyMap<String, String>(), AddonsProtocolo.lerFontes(
            """{"streams":[{"url":"https://a.invalid/v","behaviorHints":{"proxyHeaders":{"request":{"User-Agent":null}}}}]}""").single().cabecalhos)
        assertEquals("Pilot", AddonsProtocolo.lerFicha("""{"meta":{"id":"s","name":"S","videos":[{"id":"s:1:1","title":null,"name":"Pilot"}]}}""",
            "series")!!.videos.single().titulo)
    }
}
