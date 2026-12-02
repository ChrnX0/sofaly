package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.AberturaPronta
import br.paulo.tvlauncher.player.AberturaSerie
import br.paulo.tvlauncher.player.AddonsProtocolo
import br.paulo.tvlauncher.player.AddonsTmdb
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada do /find, das temporadas e dos episódios do TMDB para os addons ([AddonsTmdb]) e da abertura do
 * IntroDB ([AberturaPronta.ler]), refatoração G 02/12/2026: a mesma saída do leitor antigo (JSONObject, copiado aqui como
 * [Antigo]) nas respostas de exemplo de resources/tmdb e resources/introdb e nelas com cada campo usado trocado por um
 * tipo errado, apagado ou null. Diferença de propósito, testada à parte: null num campo de texto conta como ausente.
 */
class IntroTmdbJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/$n")!!.readText()

    /** O leitor de antes (AddonsProtocolo.kt e AberturaPronta.kt até 02/12/2026), sem mudar uma linha. */
    private object Antigo {
        private const val IMAGEM = "https://image.tmdb.org/t/p/"
        private fun imagem(caminho: String?, tam: String): String =
            caminho?.takeIf { it.matches(Regex("/[A-Za-z0-9_-]+\\.(jpg|png)")) }?.let { "$IMAGEM$tam$it" }.orEmpty()

        fun lerFind(json: String, imdb: String, tipo: String): AddonsTmdb.Achado? = runCatching {
            val o = JSONObject(json)
            val serie = tipo == "series"
            val ordem = if (serie) listOf("tv_results", "movie_results") else listOf("movie_results", "tv_results")
            for (k in ordem) {
                val r = o.optJSONArray(k)?.optJSONObject(0) ?: continue
                val ehSerie = k == "tv_results"
                val nome = r.optString(if (ehSerie) "name" else "title")
                if (nome.isBlank()) continue
                val data = r.optString(if (ehSerie) "first_air_date" else "release_date")
                return@runCatching AddonsTmdb.Achado(r.optInt("id"), ehSerie, AddonsProtocolo.Item(imdb, if (ehSerie) "series" else "movie", nome,
                    imagem(r.optString("poster_path"), "w342"), imagem(r.optString("backdrop_path"), "w780"), data.take(4),
                    r.optString("overview"), "", emptyList()))
            }
            null
        }.getOrNull()

        fun lerTemporadas(json: String): List<Int> = runCatching {
            val a = JSONObject(json).optJSONArray("seasons") ?: return@runCatching emptyList()
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optInt("season_number", -1)?.takeIf { n -> n >= 0 } }
                .distinct().sortedBy { if (it == 0) Int.MAX_VALUE else it }
        }.getOrDefault(emptyList())

        fun lerEpisodios(json: String, imdb: String, temporada: Int): List<AddonsProtocolo.Video> = runCatching {
            val a = JSONObject(json).optJSONArray("episodes") ?: return@runCatching emptyList()
            (0 until a.length()).mapNotNull { i ->
                val e = a.optJSONObject(i) ?: return@mapNotNull null
                val n = e.optInt("episode_number", -1).takeIf { it > 0 } ?: return@mapNotNull null
                AddonsProtocolo.Video(AddonsProtocolo.idEpisodio(imdb, temporada, n), e.optString("name"), temporada, n,
                    e.optString("air_date"), e.optString("overview"), imagem(e.optString("still_path"), "w300"))
            }
        }.getOrDefault(emptyList())

        fun abertura(json: String?): AberturaSerie.Marca? {
            return try {
                val o = JSONObject(json ?: return null)
                if (o.optBoolean("no_intro")) return null
                val i = o.optJSONObject("intro") ?: return null
                if (i.optDouble("confidence", 1.0) < AberturaPronta.CONFIANCA_MIN) return null
                val ini = if (i.has("start_ms")) i.getLong("start_ms") else (i.getDouble("start_sec") * 1000).toLong()
                val fim = if (i.has("end_ms")) i.getLong("end_ms") else (i.getDouble("end_sec") * 1000).toLong()
                AberturaSerie.Marca(ini, fim).takeIf { AberturaSerie.valida(it) }
            } catch (_: Exception) { null }
        }
    }

    private fun mesmaSaida(caso: String, json: String) {
        for (tipo in listOf("series", "movie")) assertEquals(caso, Antigo.lerFind(json, "tt0903747", tipo), AddonsTmdb.lerFind(json, "tt0903747", tipo))
        assertEquals(caso, Antigo.lerTemporadas(json), AddonsTmdb.lerTemporadas(json))
        assertEquals(caso, Antigo.lerEpisodios(json, "tt0903747", 1), AddonsTmdb.lerEpisodios(json, "tt0903747", 1))
        assertEquals(caso, Antigo.abertura(json), AberturaPronta.ler(json))
    }

    private val arquivos = listOf("tmdb/find-imdb.json", "tmdb/tv-seasons.json", "tmdb/season-episodes.json", "introdb/segments.json",
        "introdb/segments-sec.json", "introdb/no-intro.json")

    @Test fun respostasDeExemplo() {
        val s = AddonsTmdb.lerFind(recurso("tmdb/find-imdb.json"), "tt0903747", "series")!!
        assertEquals(1396, s.tmdb); assertTrue(s.serie); assertEquals("2008", s.item.ano)
        assertEquals(603, AddonsTmdb.lerFind(recurso("tmdb/find-imdb.json"), "tt0133093", "movie")!!.tmdb)
        assertEquals(listOf(1, 2, 3, 0), AddonsTmdb.lerTemporadas(recurso("tmdb/tv-seasons.json")))
        assertEquals(listOf(1, 2, 3), AddonsTmdb.lerEpisodios(recurso("tmdb/season-episodes.json"), "tt0903747", 1).map { it.episodio })
        assertEquals(AberturaSerie.Marca(61_000, 118_500), AberturaPronta.ler(recurso("introdb/segments.json")))
        assertEquals(AberturaSerie.Marca(40_500, 95_000), AberturaPronta.ler(recurso("introdb/segments-sec.json")))
        assertNull(AberturaPronta.ler(recurso("introdb/no-intro.json")))
        for (n in arquivos) mesmaSaida(n, recurso(n))
    }

    /** Valores do tipo errado; "sumir" apaga o campo (num item de lista, põe null). */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", " 77 ", "12.7", "0.5", "true", "FALSE", "null", "Matrix",
        "/abc.jpg", "/x y.png", "2008-01-20", 7, 0, -1, 2.9, 0.3, 1e3, 40.5, 61_000, 1_487_889_741L, true, false, JSONObject().put("name", "x"),
        JSONObject().put("start_ms", 5), JSONArray().put(1).put("b"), JSONArray().put(JSONObject().put("season_number", 4)), JSONArray(), JSONObject(), "sumir")

    /** Campos de texto em que null é a diferença de propósito (fora da troca por null). */
    private val textos = setOf("name", "title", "first_air_date", "release_date", "overview", "air_date", "poster_path", "backdrop_path", "still_path")

    private fun trocar(raiz: Any, caminho: List<String>, v: Any) {
        val passo = caminho.first(); val resto = caminho.drop(1)
        when (raiz) {
            is JSONObject -> {
                if (passo == "*") { for (k in raiz.keys().asSequence().toList()) trocar(raiz, listOf(k) + resto, v); return }
                if (resto.isEmpty()) { if (v == "sumir") raiz.remove(passo) else raiz.put(passo, v); return }
                raiz.opt(passo)?.let { trocar(it, resto, v) }
            }
            is JSONArray -> {
                val idx = if (passo == "*") (0 until raiz.length()).toList() else listOf(passo.toIntOrNull() ?: return)
                for (i in idx) {
                    if (i >= raiz.length()) continue
                    if (resto.isEmpty()) { if (v == "sumir") raiz.put(i, JSONObject.NULL) else raiz.put(i, v) } else trocar(raiz.get(i), resto, v)
                }
            }
        }
    }

    private fun partes(c: String) = c.replace("[", ".").replace("]", "").split('.').filter { it.isNotEmpty() }

    @Test fun tortosDaoAMesmaSaida() {
        val hit = listOf("", ".id", ".title", ".name", ".release_date", ".first_air_date", ".poster_path", ".backdrop_path", ".overview")
        val intro = listOf("no_intro", "intro", "intro.confidence", "intro.start_ms", "intro.end_ms", "*")
        val caminhos = mapOf(
            "tmdb/find-imdb.json" to listOf("movie_results", "tv_results", "*") + hit.map { "movie_results[0]$it" } + hit.map { "tv_results[0]$it" },
            "tmdb/tv-seasons.json" to listOf("seasons", "seasons[*]", "seasons[1]", "seasons[*].season_number", "seasons[0].season_number"),
            "tmdb/season-episodes.json" to listOf("episodes", "episodes[*]", "episodes[0]") +
                listOf("episode_number", "name", "air_date", "overview", "still_path").flatMap { listOf("episodes[*].$it", "episodes[0].$it") },
            "introdb/segments.json" to intro,
            "introdb/segments-sec.json" to intro + listOf("intro.start_sec", "intro.end_sec"),
            "introdb/no-intro.json" to intro)
        var n = 0
        for ((arq, cs) in caminhos) for (c in cs) {
            val p = partes(c)
            val ehTexto = p.last() in textos
            for (v in tortos.filter { !(ehTexto && (it is JSONArray || it is JSONObject) && "/" in it.toString()) } +
                    if (ehTexto) emptyList() else listOf<Any>(JSONObject.NULL)) {
                val o = JSONObject(recurso(arq)); trocar(o, p, v)
                mesmaSaida("$arq $c=$v", o.toString()); n++
            }
        }
        assertTrue("só $n variações", n > 2000)
        for (t in listOf("", "{", "[]", "null", "7", "\"x\"", "{}", """{"intro":[]}""", """{"intro":{}}""", """{"seasons":{}}""",
                """{"episodes":[1,null,{}]}""", """{"movie_results":[1,{"title":"x"}]}""", """{"no_intro":"TRUE","intro":{"start_ms":1,"end_ms":99999}}"""))
            mesmaSaida(t, t)
    }

    @Test fun nullDeTextoContaComoAusenteDePropósito() {
        // Antes (org.json do Android): o título null virava o título "null" e a sinopse "null".
        assertNull(AddonsTmdb.lerFind("""{"movie_results":[{"id":1,"title":null}]}""", "tt0133093", "movie"))
        val e = AddonsTmdb.lerEpisodios("""{"episodes":[{"episode_number":1,"name":null,"overview":null,"air_date":null}]}""", "tt0903747", 1).single()
        assertEquals("", e.titulo); assertEquals("", e.sinopse); assertEquals("", e.lancado)
    }
}
