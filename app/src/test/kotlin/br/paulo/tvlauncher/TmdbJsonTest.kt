package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.InfoExterna
import br.paulo.tvlauncher.player.InfoExterna.Candidato
import br.paulo.tvlauncher.player.InfoExterna.Colecao
import br.paulo.tvlauncher.player.InfoExterna.Detalhe
import br.paulo.tvlauncher.player.InfoExterna.ProximoEp
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada do TMDB (TmdbModels, refatoração G, 02/12/2026): a mesma saída do leitor antigo (JSONObject campo a
 * campo, copiado aqui como [Antigo]) nas respostas de exemplo de resources/tmdb (no formato das respostas reais, com
 * append_to_response=credits/aggregate_credits,external_ids,videos) e nelas com cada campo usado trocado por um tipo
 * errado, apagado ou null. Diferença de propósito, testada à parte: null num campo de texto é vazio (antes, o texto "null").
 */
class TmdbJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/tmdb/$n")!!.readText()

    /** O leitor de antes, sem mudar uma linha (InfoExterna.kt até 02/12/2026). */
    private object Antigo {
        fun lerBusca(json: String, serie: Boolean): List<Candidato> {
            val a = runCatching { JSONObject(json).optJSONArray("results") }.getOrNull() ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
                val data = o.optString(if (serie) "first_air_date" else "release_date")
                Candidato(id, o.optString(if (serie) "name" else "title"), o.optString(if (serie) "original_name" else "original_title"),
                    data.take(4).toIntOrNull()?.takeIf { it in 1880..2100 }, o.optDouble("popularity", 0.0))
            }
        }

        fun escolherTrailer(videos: JSONArray?, idiomaTv: String): String {
            if (videos == null) return ""
            val lingua = idiomaTv.substringBefore('-').lowercase()
            data class V(val chave: String, val tipo: Int, val lingua: Int, val oficial: Boolean)
            val lista = (0 until videos.length()).mapNotNull { i ->
                val o = videos.optJSONObject(i) ?: return@mapNotNull null
                val chave = o.optString("key")
                if (!o.optString("site").equals("YouTube", true) || !chave.matches(Regex("[A-Za-z0-9_-]{6,20}"))) return@mapNotNull null
                val tipo = when (o.optString("type")) { "Trailer" -> 0; "Teaser" -> 1; else -> return@mapNotNull null }
                val l = when (o.optString("iso_639_1").lowercase()) { lingua -> 0; "en" -> 1; else -> 2 }
                V(chave, tipo, l, o.optBoolean("official"))
            }
            return lista.sortedWith(compareBy<V>({ it.tipo }, { it.lingua }, { if (it.oficial) 0 else 1 })).firstOrNull()?.chave.orEmpty()
        }

        fun lerDetalhe(json: String, serie: Boolean): Detalhe? = runCatching {
            val o = JSONObject(json)
            val id = o.optInt("id").takeIf { it > 0 } ?: return null
            val imdb = (o.optJSONObject("external_ids")?.optString("imdb_id") ?: "").ifBlank { o.optString("imdb_id") }
                .takeIf { it.matches(Regex("tt\\d{5,10}")) }.orEmpty()
            val creditos = o.optJSONObject(if (serie) "aggregate_credits" else "credits")?.optJSONArray("cast")
            val diretor = if (serie) "" else o.optJSONObject("credits")?.optJSONArray("crew")?.let { c ->
                (0 until c.length()).mapNotNull { c.optJSONObject(it) }.filter { it.optString("job") == "Director" }
                    .mapNotNull { it.optString("name").takeIf { n -> n.isNotBlank() } }.distinct().take(2).joinToString(", ")
            }.orEmpty()
            val elenco = creditos?.let { c -> (0 until minOf(c.length(), 6)).mapNotNull { c.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } } }.orEmpty()
            val generos = o.optJSONArray("genres")?.let { g -> (0 until g.length()).mapNotNull { g.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } } }.orEmpty()
            val col = o.optJSONObject("belongs_to_collection")?.let { c -> c.optInt("id").takeIf { it > 0 }?.let { Colecao(it, c.optString("name")) } }
            val prox = o.optJSONObject("next_episode_to_air")?.let { p ->
                val d = p.optString("air_date")
                if (d.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) ProximoEp(d, p.optInt("season_number"), p.optInt("episode_number")) else null
            }
            Detalhe(id, imdb, o.optString("overview").trim().take(1500), elenco, generos.take(3), col, prox,
                noAr = serie && (o.optBoolean("in_production") || prox != null),
                trailer = escolherTrailer(o.optJSONObject("videos")?.optJSONArray("results"), InfoExterna.idiomaTmdb()), diretor = diretor,
                poster = InfoExterna.urlPoster(o.optString("poster_path")), temporadas = if (serie) o.optInt("number_of_seasons").coerceAtLeast(0) else 0)
        }.getOrNull()

        fun lerColecao(json: String): List<Candidato> {
            val a = runCatching { JSONObject(json).optJSONArray("parts") }.getOrNull() ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
                Candidato(id, o.optString("title"), o.optString("original_title"), o.optString("release_date").take(4).toIntOrNull(), 0.0)
            }.sortedBy { it.ano ?: Int.MAX_VALUE }
        }
    }

    // ---------------------------------------------------------------- respostas inteiras

    @Test fun respostasDeExemplo() {
        val filme = InfoExterna.lerDetalhe(recurso("movie-detail.json"), serie = false)!!
        assertEquals("tt15239678", filme.imdb)
        assertEquals(listOf("Timothée Chalamet", "Zendaya", "Rebecca Ferguson", "Josh Brolin", "Austin Butler"), filme.elenco)
        assertEquals("Denis Villeneuve", filme.diretor)
        assertEquals(Colecao(726871, "Duna: Coleção"), filme.colecao)
        val serie = InfoExterna.lerDetalhe(recurso("tv-airing.json"), serie = true)!!
        assertEquals(ProximoEp("2026-06-21", 3, 1), serie.proximo)
        assertEquals("tt11198330", serie.imdb)
        assertTrue(serie.noAr)
        for (n in listOf("movie-detail.json", "tv-detail.json", "tv-airing.json")) for (s in listOf(false, true))
            assertEquals("$n serie=$s", Antigo.lerDetalhe(recurso(n), s), InfoExterna.lerDetalhe(recurso(n), s))
        for (n in listOf("search-movie.json", "search-tv.json")) for (s in listOf(false, true))
            assertEquals("$n serie=$s", Antigo.lerBusca(recurso(n), s), InfoExterna.lerBusca(recurso(n), s))
        assertEquals(3, InfoExterna.lerColecao(recurso("collection.json")).size)
        assertEquals(Antigo.lerColecao(recurso("collection.json")), InfoExterna.lerColecao(recurso("collection.json")))
        val videos = JSONObject(recurso("movie-detail.json")).getJSONObject("videos").getJSONArray("results")
        for (l in listOf("pt-BR", "en-US", "fr")) assertEquals(l, Antigo.escolherTrailer(videos, l), InfoExterna.escolherTrailer(videos, l))
    }

    // ---------------------------------------------------------------- cada campo torto

    /** Valores do tipo errado; "sumir" apaga o campo. */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", "true", "FALSE", "2024-01-02", 7, 0, -1, 2.9, 1e3,
        true, false, JSONObject().put("a", 1), JSONArray().put(1).put("b"), JSONArray(), JSONObject(), "sumir")

    /** Campos de texto: o null deles é a diferença de propósito (fica fora daqui, no teste dela). */
    private val textos = setOf("name", "job", "title", "original_title", "original_name", "release_date", "first_air_date", "air_date",
        "key", "site", "type", "iso_639_1", "imdb_id", "overview", "poster_path")

    /** Troca o valor em [caminho] ("a.b[2].c"); "[*]" = todos os itens da lista. Caminho que não existe: nada. */
    private fun trocar(raiz: Any, caminho: List<String>, v: Any) {
        val passo = caminho.first(); val resto = caminho.drop(1)
        when (raiz) {
            is JSONObject -> {
                if (resto.isEmpty()) { if (v == "sumir") raiz.remove(passo) else raiz.put(passo, v); return }
                raiz.opt(passo)?.let { trocar(it, resto, v) }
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

    private fun partes(c: String) = c.replace("[", ".").replace("]", "").split('.')

    private fun variantes(json: String, caminhos: List<String>): Sequence<Pair<String, String>> = sequence {
        for (c in caminhos) {
            val campo = partes(c).last()
            for (v in tortos + if (campo in textos) emptyList() else listOf(JSONObject.NULL)) {
                val o = JSONObject(json); trocar(o, partes(c), v)
                yield("$c=$v" to o.toString())
            }
        }
    }

    @Test fun detalheTortoDaAMesmaSaida() {
        val caminhos = listOf("id", "imdb_id", "overview", "poster_path", "in_production", "number_of_seasons",
            "external_ids", "external_ids.imdb_id", "credits", "credits.cast", "credits.cast[0]", "credits.cast[*].name",
            "credits.crew", "credits.crew[0]", "credits.crew[*].job", "credits.crew[0].name", "aggregate_credits", "aggregate_credits.cast",
            "aggregate_credits.cast[1]", "aggregate_credits.cast[*].name", "genres", "genres[1]", "genres[*].name",
            "belongs_to_collection", "belongs_to_collection.id", "belongs_to_collection.name", "next_episode_to_air",
            "next_episode_to_air.air_date", "next_episode_to_air.season_number", "next_episode_to_air.episode_number",
            "videos", "videos.results", "videos.results[0]", "videos.results[*].key", "videos.results[*].site",
            "videos.results[*].type", "videos.results[*].iso_639_1", "videos.results[*].official")
        var n = 0
        for (arq in listOf("movie-detail.json", "tv-detail.json", "tv-airing.json")) for ((caso, json) in variantes(recurso(arq), caminhos)) {
            for (s in listOf(false, true)) assertEquals("$arq $caso serie=$s", Antigo.lerDetalhe(json, s), InfoExterna.lerDetalhe(json, s))
            n++
        }
        assertTrue(n > 2000)
    }

    @Test fun buscaEColecaoTortasDaoAMesmaSaida() {
        val caminhos = listOf("results", "results[0]", "results[*].id", "results[*].title", "results[*].name", "results[*].original_title",
            "results[*].original_name", "results[*].release_date", "results[*].first_air_date", "results[*].popularity")
        for (arq in listOf("search-movie.json", "search-tv.json")) for ((caso, json) in variantes(recurso(arq), caminhos))
            for (s in listOf(false, true)) assertEquals("$arq $caso serie=$s", Antigo.lerBusca(json, s), InfoExterna.lerBusca(json, s))
        val col = listOf("parts", "parts[0]", "parts[*].id", "parts[*].title", "parts[*].original_title", "parts[*].release_date")
        for ((caso, json) in variantes(recurso("collection.json"), col)) assertEquals(caso, Antigo.lerColecao(json), InfoExterna.lerColecao(json))
        for (t in listOf("", "{", "[]", "[1]", "null", "7", "\"x\"", "{}", """{"results":{}}""", """{"parts":"x"}""")) {
            assertEquals(t, Antigo.lerBusca(t, false), InfoExterna.lerBusca(t, false))
            assertEquals(t, Antigo.lerColecao(t), InfoExterna.lerColecao(t))
            assertEquals(t, Antigo.lerDetalhe(t, false), InfoExterna.lerDetalhe(t, false))
        }
    }

    @Test fun nullDeTextoViraVazioDePropósito() {
        // Antes: overview null virava a sinopse "null"; external_ids.imdb_id null ("null") não deixava usar o imdb_id de cima.
        val d = InfoExterna.lerDetalhe("""{"id":7,"overview":null,"external_ids":{"imdb_id":null},"imdb_id":"tt1234567",
            "genres":[{"name":null},{"name":"Drama"}],"belongs_to_collection":{"id":3,"name":null}}""", serie = false)!!
        assertEquals("", d.sinopse)
        assertEquals("tt1234567", d.imdb)
        assertEquals(listOf("Drama"), d.generos)
        assertEquals(Colecao(3, ""), d.colecao)
        assertEquals(listOf(Candidato(9, "", "", null, 0.0)), InfoExterna.lerBusca("""{"results":[{"id":9,"title":null,"original_title":null}]}""", false))
    }
}
