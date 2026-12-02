package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.Classificacao
import br.paulo.tvlauncher.player.InfoExterna
import br.paulo.tvlauncher.player.TraktDetails
import br.paulo.tvlauncher.player.TraktDetails.Achado
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada da ficha do Trakt (TraktModels, refatoração G, 02/12/2026): a mesma saída do leitor antigo (JSONObject
 * campo a campo, copiado aqui como [Antigo]) nas respostas de exemplo de resources/trakt (no formato da documentação do
 * Trakt, com os campos extras de extended=full) e nelas com cada campo usado trocado por um tipo errado, apagado ou null.
 * Aqui null de texto já era vazio antes (TraktDetails.txt), então não há diferença de propósito.
 */
class TraktJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/trakt/$n")!!.readText()
    private val fuso = TimeZone.getTimeZone("America/Sao_Paulo")

    /** O leitor de antes, sem mudar uma linha (TraktDetails.kt até 02/12/2026). */
    private object Antigo {
        private fun tipo(serie: Boolean) = if (serie) "show" else "movie"

        fun lerBusca(json: String, serie: Boolean): List<Achado> {
            val a = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val r = a.optJSONObject(i) ?: return@mapNotNull null
                achadoDe(r.optJSONObject(tipo(serie)) ?: return@mapNotNull null, r.optDouble("score", 0.0))
            }
        }

        private fun achadoDe(o: JSONObject, pontos: Double): Achado? {
            val ids = o.optJSONObject("ids") ?: return null
            val trakt = ids.optInt("trakt").takeIf { it > 0 } ?: return null
            val tmdb = ids.optInt("tmdb").takeIf { it > 0 } ?: return null
            return Achado(trakt, tmdb, txt(o, "title"), txt(o, "original_title"), o.optInt("year").takeIf { it in 1880..2100 }, pontos)
        }

        fun lerPorTmdb(json: String, serie: Boolean): JSONObject? =
            runCatching { JSONArray(json).optJSONObject(0)?.optJSONObject(tipo(serie)) }.getOrNull()

        fun txt(o: JSONObject?, campo: String): String = if (o == null || o.isNull(campo)) "" else o.optString(campo)

        fun traktDe(o: JSONObject?): Int? = o?.optJSONObject("ids")?.optInt("trakt")?.takeIf { it > 0 }

        fun lerTraducao(json: String, pais: String): Pair<String, String>? = runCatching {
            val a = JSONArray(json)
            val l = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            val boa = l.filter { txt(it, "overview").isNotBlank() || txt(it, "title").isNotBlank() }
            val t = boa.firstOrNull { txt(it, "country").equals(pais, true) } ?: boa.firstOrNull() ?: return@runCatching null
            txt(t, "title").trim() to txt(t, "overview").trim()
        }.getOrNull()

        fun lerPessoas(json: String): Pair<List<String>, String> = runCatching {
            val o = JSONObject(json)
            val elenco = o.optJSONArray("cast")?.let { c ->
                (0 until c.length()).mapNotNull { c.optJSONObject(it)?.optJSONObject("person")?.let { txt(it, "name") }?.takeIf { n -> n.isNotBlank() } }
            }.orEmpty().distinct().take(6)
            val diretor = o.optJSONObject("crew")?.optJSONArray("directing")?.let { d ->
                (0 until d.length()).mapNotNull { d.optJSONObject(it) }.filter { p ->
                    txt(p, "job") == "Director" || p.optJSONArray("jobs")?.let { j -> (0 until j.length()).any { j.optString(it) == "Director" } } == true
                }.mapNotNull { it.optJSONObject("person")?.let { pe -> txt(pe, "name") }?.takeIf { n -> n.isNotBlank() } }
            }.orEmpty().distinct().take(2).joinToString(", ")
            elenco to diretor
        }.getOrDefault(emptyList<String>() to "")

        fun lerProximo(json: String, fuso: TimeZone): InfoExterna.ProximoEp? = runCatching {
            if (json.isBlank()) return null
            val o = JSONObject(json)
            val quando = txt(o, "first_aired").takeIf { it.isNotBlank() } ?: return null
            val utc = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val ms = utc.parse(quando.take(19))?.time ?: return null
            val dia = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = fuso }.format(java.util.Date(ms))
            InfoExterna.ProximoEp(dia, o.optInt("season"), o.optInt("number")).takeIf { it.temporada > 0 && it.numero > 0 }
        }.getOrNull()

        fun idade(json: String, serie: Boolean): Int? {
            val a = runCatching { JSONArray(json) }.getOrNull() ?: return null
            val o = a.optJSONObject(0)?.optJSONObject(tipo(serie)) ?: return Classificacao.SEM
            return txt(o, "certification").takeIf { it.isNotBlank() }?.let { Classificacao.idadeEua(it) } ?: Classificacao.SEM
        }

        fun lerTemporadas(json: String): Int = runCatching {
            val a = JSONArray(json)
            (0 until a.length()).count { (a.optJSONObject(it)?.optInt("number") ?: 0) > 0 }
        }.getOrDefault(0)

        fun detalhe(tmdb: Int, item: JSONObject, serie: Boolean, traducao: Pair<String, String>?, pessoas: Pair<List<String>, String>,
                    proximo: InfoExterna.ProximoEp?, temporadas: Int): InfoExterna.Detalhe {
            val imdb = txt(item.optJSONObject("ids"), "imdb").takeIf { InfoExterna.idImdbValido(it) }.orEmpty()
            val sinopse = traducao?.second?.takeIf { it.isNotBlank() } ?: txt(item, "overview").trim()
            return InfoExterna.Detalhe(tmdb, imdb, sinopse.take(1500), pessoas.first, emptyList(), null, proximo,
                noAr = serie && (TraktDetails.noAr(txt(item, "status")) || proximo != null),
                trailer = TraktDetails.trailer(txt(item, "trailer")), diretor = if (serie) "" else pessoas.second,
                poster = "", temporadas = if (serie) temporadas else 0)
        }

        fun lerEpisodio(json: String, traducao: Pair<String, String>?): Pair<String, String>? = runCatching {
            val o = JSONObject(json)
            val resumo = traducao?.second?.takeIf { it.isNotBlank() } ?: txt(o, "overview").trim()
            if (resumo.isEmpty()) null else (traducao?.first?.takeIf { it.isNotBlank() } ?: txt(o, "title").trim()) to resumo.take(900)
        }.getOrNull()
    }

    // ---------------------------------------------------------------- respostas inteiras

    @Test fun respostasDeExemplo() {
        assertEquals(listOf(238, 240, 4), TraktDetails.lerBusca(recurso("search-movie.json"), false).map { it.tmdb })   // sem tmdb ou sem trakt saem; ano estranho fica sem ano
        val item = TraktDetails.lerPorTmdb(recurso("search-tmdb-show.json"), true)!!
        assertEquals(154997, TraktDetails.traktDe(item))
        assertEquals(18, TraktDetails.idade(recurso("search-tmdb-show.json"), true))
        assertEquals("O Poderoso Chefão" to "Resumo do Brasil.", TraktDetails.lerTraducao(recurso("translations.json"), "br"))
        assertEquals(listOf("Marlon Brando", "Al Pacino") to "Francis Ford Coppola, Diretora Dois", TraktDetails.lerPessoas(recurso("people.json")))
        assertEquals(InfoExterna.ProximoEp("2026-11-19", 2, 5), TraktDetails.lerProximo(recurso("next-episode.json"), fuso))
        assertEquals(2, TraktDetails.lerTemporadas(recurso("seasons.json")))
        for (n in listOf("search-movie.json", "search-tmdb-show.json", "translations.json", "people.json", "next-episode.json", "seasons.json"))
            mesmaSaida(n, recurso(n))
    }

    private fun mesmaSaida(caso: String, json: String) {
        for (s in listOf(false, true)) {
            assertEquals("$caso serie=$s", Antigo.lerBusca(json, s), TraktDetails.lerBusca(json, s))
            assertEquals("$caso serie=$s", Antigo.idade(json, s), TraktDetails.idade(json, s))
            val velho = Antigo.lerPorTmdb(json, s); val novo = TraktDetails.lerPorTmdb(json, s)
            assertEquals("$caso serie=$s", velho == null, novo == null)
            assertEquals("$caso serie=$s", Antigo.traktDe(velho), TraktDetails.traktDe(novo))
            if (velho != null && novo != null) for (trad in listOf(null, "T" to "", "T" to "Resumo")) for (prox in listOf(null, InfoExterna.ProximoEp("2026-01-01", 1, 2)))
                assertEquals("$caso serie=$s", Antigo.detalhe(7, velho, s, trad, listOf("A") to "D", prox, 3), TraktDetails.detalhe(7, novo, s, trad, listOf("A") to "D", prox, 3))
        }
        for (p in listOf("br", "PT", "us")) assertEquals("$caso $p", Antigo.lerTraducao(json, p), TraktDetails.lerTraducao(json, p))
        assertEquals(caso, Antigo.lerPessoas(json), TraktDetails.lerPessoas(json))
        assertEquals(caso, Antigo.lerProximo(json, fuso), TraktDetails.lerProximo(json, fuso))
        assertEquals(caso, Antigo.lerTemporadas(json), TraktDetails.lerTemporadas(json))
        for (trad in listOf(null, "T" to "", "T" to "R")) assertEquals(caso, Antigo.lerEpisodio(json, trad), TraktDetails.lerEpisodio(json, trad))
    }

    // ---------------------------------------------------------------- cada campo torto

    /** Valores do tipo errado; "sumir" apaga o campo. Null entra em tudo: o txt de antes já dava "" para ele. */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", " 77 ", "1999", "true", "Director", "returning series",
        "br", "TV-MA", "PG-13", "tt1234567", "https://youtu.be/sY1S34973zA", "2026-11-20T01:00:00.000Z", "2026-13-45T99:00:00",
        7, 0, -1, 2.9, 1e3, 1972, true, false, JSONObject().put("a", 1), JSONObject().put("name", "Z"), JSONArray().put(1).put("b"),
        JSONArray().put("Director"), JSONArray(), JSONObject(), JSONObject.NULL, "sumir")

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

    @Test fun tortosDaoAMesmaSaida() {
        val item = listOf("ids", "ids.trakt", "ids.tmdb", "ids.imdb", "title", "original_title", "year", "overview", "status", "trailer", "certification")
        val porArquivo = mapOf(
            "search-movie.json" to listOf("[0]", "[*].score", "[0].score", "[*].movie", "[0].movie", "[*].show") + item.map { "[*].movie.$it" } +
                listOf("[0].movie.ids.tmdb", "[1].movie.year"),
            "search-tmdb-show.json" to listOf("[0]", "[0].score", "[0].show", "[0].movie") + item.map { "[0].show.$it" },
            "translations.json" to listOf("[0]", "[*].title", "[0].title", "[*].overview", "[1].overview", "[*].country", "[1].country", "[0].country"),
            "people.json" to listOf("cast", "cast[0]", "cast[*].person", "cast[0].person", "cast[*].person.name", "cast[1].person.name", "crew",
                "crew.directing", "crew.directing[0]", "crew.directing[*].job", "crew.directing[0].job", "crew.directing[*].jobs",
                "crew.directing[0].jobs", "crew.directing[2].jobs[1]", "crew.directing[*].jobs[0]", "crew.directing[*].person",
                "crew.directing[*].person.name", "crew.directing[2].person.name"),
            "next-episode.json" to listOf("season", "number", "first_aired", "title", "overview"),
            "seasons.json" to listOf("[0]", "[1]", "[*].number", "[1].number", "[3].number"),
        )
        var n = 0
        for ((arq, caminhos) in porArquivo) for ((caso, json) in variantes(recurso(arq), caminhos)) { mesmaSaida("$arq $caso", json); n++ }
        assertTrue(n > 2400)
        for (t in listOf("", " ", "{", "[]", "[1]", "[null]", "null", "7", "\"x\"", "{}", """{"cast":{}}""", """[{"movie":7}]""",
                """{"crew":[]}""", """[{"show":{"ids":[]}}]""")) mesmaSaida(t, t)
    }
}
