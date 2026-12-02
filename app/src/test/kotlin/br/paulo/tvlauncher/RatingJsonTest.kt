package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.InfoExterna
import br.paulo.tvlauncher.player.InfoExterna.SimklDoArquivo
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada das notas do Trakt e do Simkl (RatingModels, refatoração G, 02/12/2026): a mesma saída do leitor antigo
 * (JSONObject campo a campo, copiado aqui como [Antigo]) nas respostas de exemplo de resources/ratings (no formato das
 * respostas reais) e nelas com cada campo usado trocado por um tipo errado, apagado ou null.
 */
class RatingJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/ratings/$n")!!.readText()

    /** O leitor de antes, sem mudar uma linha (InfoExterna.kt até 02/12/2026). */
    private object Antigo {
        fun lerNotaTrakt(json: String, serie: Boolean): Float? = runCatching {
            val a = JSONArray(json)
            val tipo = if (serie) "show" else "movie"
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i)?.takeIf { it.optString("type") == tipo }?.optJSONObject(tipo) ?: continue
                val nota = o.optDouble("rating", Double.NaN).takeIf { !it.isNaN() && it > 0 && it <= 10 } ?: return@runCatching null
                return@runCatching if (o.optInt("votes", 0) >= InfoExterna.TRAKT_MIN_VOTOS) nota.toFloat() else null
            }
            null
        }.getOrNull()

        fun lerNotaSimkl(json: String): Float? = runCatching { notaSimklDe(JSONObject(json)) }.getOrNull()

        private fun notaSimklDe(o: JSONObject): Float? {
            val s = o.optJSONObject("ratings")?.optJSONObject("simkl") ?: return null
            val nota = s.optDouble("rating", Double.NaN).takeIf { !it.isNaN() && it > 0 && it <= 10 } ?: return null
            return if (s.optInt("votes", 0) >= InfoExterna.SIMKL_MIN_VOTOS) nota.toFloat() else null
        }

        fun lerArquivoSimkl(json: String, serie: Boolean): Map<Pair<Boolean, Int>, SimklDoArquivo> = runCatching {
            val itens: List<JSONObject> = when (val raiz = org.json.JSONTokener(json).nextValue()) {
                is JSONArray -> (0 until raiz.length()).mapNotNull { raiz.optJSONObject(it) }
                is JSONObject -> raiz.optJSONObject("metadata")?.let { m -> m.keys().asSequence().mapNotNull { m.optJSONObject(it) }.toList() }.orEmpty()
                else -> emptyList()
            }
            val r = HashMap<Pair<Boolean, Int>, SimklDoArquivo>()
            for (i in itens) {
                val ids = i.optJSONObject("ids") ?: continue
                val tmdb = ids.optString("tmdb").trim().toIntOrNull()?.takeIf { it > 0 } ?: continue
                val id = (ids.optInt("simkl_id", 0).takeIf { it > 0 } ?: ids.optInt("simkl", 0)).takeIf { it > 0 } ?: continue
                val ehSerie = serie && i.optString("anime_type") != "movie"
                r.putIfAbsent(ehSerie to tmdb, SimklDoArquivo(id, notaSimklDe(i)))
            }
            r as Map<Pair<Boolean, Int>, SimklDoArquivo>
        }.getOrDefault(emptyMap())
    }

    // ---------------------------------------------------------------- respostas inteiras

    @Test fun respostasDeExemplo() {
        assertEquals(8.6f, InfoExterna.lerNotaTrakt(recurso("trakt-search-movie.json"), serie = false)!!, 0.001f)
        assertEquals(8.9f, InfoExterna.lerNotaTrakt(recurso("trakt-search-show.json"), serie = true)!!, 0.001f)
        assertEquals(8.6f, InfoExterna.lerNotaSimkl(recurso("simkl-movie.json"))!!, 0.001f)
        val t = InfoExterna.lerArquivoSimkl(recurso("simkl-trending.json"), serie = true)
        assertEquals(SimklDoArquivo(2533163, 7.37f), t[true to 1148540])   // o primeiro com o mesmo TMDB fica
        assertEquals(SimklDoArquivo(8, 8.2f), t[false to 88])               // anime_type movie = filme, id em "simkl"
        val c = InfoExterna.lerArquivoSimkl(recurso("simkl-calendar.json"), serie = true)
        assertEquals(setOf(true to 1434, false to 500, true to 501), c.keys)
        for (n in listOf("trakt-search-movie.json", "trakt-search-show.json")) for (s in listOf(false, true))
            assertEquals("$n serie=$s", Antigo.lerNotaTrakt(recurso(n), s), InfoExterna.lerNotaTrakt(recurso(n), s))
        for (n in listOf("simkl-movie.json", "simkl-trending.json", "simkl-calendar.json")) {
            assertEquals(n, Antigo.lerNotaSimkl(recurso(n)), InfoExterna.lerNotaSimkl(recurso(n)))
            for (s in listOf(false, true)) assertEquals("$n serie=$s", Antigo.lerArquivoSimkl(recurso(n), s), InfoExterna.lerArquivoSimkl(recurso(n), s))
        }
    }

    // ---------------------------------------------------------------- cada campo torto

    /** Valores do tipo errado; "sumir" apaga o campo. Null entra também: aqui ele não muda a saída (texto "null" não é id nem tipo). */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", "9.95", "10", "10.5", "19", "20", "20.7", "true",
        "movie", "show", "tv", "1434", " 77 ", "1148540", 7, 0, -1, 2.9, 8.25, 10, 11, 19, 20, 1e3, 77, 1434, true, false,
        JSONObject().put("a", 1), JSONArray().put(1).put("b"), JSONArray(), JSONObject(), JSONObject.NULL, "sumir")

    /** Troca o valor em [caminho] ("a.b[2].c"); "*" = todos os itens da lista ou chaves do objeto. Caminho que não existe: nada. */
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

    private fun variantes(json: String, caminhos: List<String>): Sequence<Pair<String, String>> = sequence {
        val lista = json.trimStart().startsWith("[")
        for (c in caminhos) for (v in tortos) {
            val o: Any = if (lista) JSONArray(json) else JSONObject(json)
            trocar(o, partes(c), v)
            yield("$c=$v" to o.toString())
        }
    }

    @Test fun traktTortoDaAMesmaSaida() {
        val caminhos = listOf("[0]", "[*].type", "[0].type", "[*].movie", "[0].movie", "[*].show", "[*].movie.rating",
            "[0].movie.rating", "[*].movie.votes", "[0].movie.votes", "[*].show.rating", "[*].show.votes")
        var n = 0
        for (arq in listOf("trakt-search-movie.json", "trakt-search-show.json")) for ((caso, json) in variantes(recurso(arq), caminhos)) {
            for (s in listOf(false, true)) assertEquals("$arq $caso serie=$s", Antigo.lerNotaTrakt(json, s), InfoExterna.lerNotaTrakt(json, s))
            n++
        }
        assertTrue(n > 900)
    }

    @Test fun simklTortoDaAMesmaSaida() {
        val ficha = listOf("ratings", "ratings.simkl", "ratings.simkl.rating", "ratings.simkl.votes", "ratings.imdb")
        for ((caso, json) in variantes(recurso("simkl-movie.json"), ficha)) assertEquals(caso, Antigo.lerNotaSimkl(json), InfoExterna.lerNotaSimkl(json))
        val trending = listOf("[0]", "[*].ids", "[*].ids.tmdb", "[0].ids.tmdb", "[*].ids.simkl_id", "[0].ids.simkl_id", "[*].ids.simkl",
            "[*].anime_type", "[*].ratings", "[*].ratings.simkl", "[*].ratings.simkl.rating", "[0].ratings.simkl.votes")
        val calendario = listOf("metadata", "metadata.*", "metadata.3437", "metadata.*.ids", "metadata.*.ids.tmdb", "metadata.3437.ids.tmdb",
            "metadata.*.ids.simkl_id", "metadata.*.anime_type", "metadata.9.anime_type", "metadata.*.ratings", "metadata.*.ratings.simkl",
            "metadata.*.ratings.simkl.rating", "metadata.*.ratings.simkl.votes", "calendar")
        var n = 0
        for ((arq, caminhos) in listOf("simkl-trending.json" to trending, "simkl-calendar.json" to calendario))
            for ((caso, json) in variantes(recurso(arq), caminhos)) {
                for (s in listOf(false, true)) assertEquals("$arq $caso serie=$s", Antigo.lerArquivoSimkl(json, s), InfoExterna.lerArquivoSimkl(json, s))
                n++
            }
        assertTrue(n > 900)
        for (t in listOf("", "{", "[]", "[1]", "null", "7", "\"x\"", "{}", """{"metadata":[]}""", """{"ratings":"x"}""", """[{"ids":7}]""")) {
            assertEquals(t, Antigo.lerNotaTrakt(t, false), InfoExterna.lerNotaTrakt(t, false))
            assertEquals(t, Antigo.lerNotaSimkl(t), InfoExterna.lerNotaSimkl(t))
            assertEquals(t, Antigo.lerArquivoSimkl(t, true), InfoExterna.lerArquivoSimkl(t, true))
        }
    }
}
