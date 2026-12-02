package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.ElencoTmdb
import br.paulo.tvlauncher.player.ElencoTmdb.Creditos
import br.paulo.tvlauncher.player.ElencoTmdb.Pessoa
import br.paulo.tvlauncher.player.OndeAssistir
import br.paulo.tvlauncher.player.OndeAssistir.Achado
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada do elenco, da pessoa, dos créditos, do episódio, dos provedores e da busca multi do TMDB (TmdbModels,
 * refatoração G, 02/12/2026): a mesma saída do leitor antigo (JSONObject campo a campo, copiado aqui como [Antigo]) nas
 * respostas de exemplo de resources/tmdb (no formato das respostas reais) e nelas com cada campo usado trocado por um
 * tipo errado, apagado ou null. Diferença de propósito, testada à parte: null num campo de texto é vazio (antes, o
 * texto "null", que virava personagem, nome de serviço ou "outro nome" da pessoa).
 */
class TmdbCastJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/tmdb/$n")!!.readText()

    /** O leitor de antes, sem mudar uma linha (ElencoTmdb.kt e OndeAssistir.kt até 02/12/2026). */
    private object Antigo {
        fun lerEpisodio(json: String): Pair<String, String>? = runCatching {
            val o = JSONObject(json)
            val resumo = o.optString("overview").trim()
            if (resumo.isEmpty()) null else o.optString("name").trim() to resumo.take(900)
        }.getOrNull()

        fun lerElenco(json: String): List<Pessoa> = runCatching {
            val c = JSONObject(json).optJSONArray("cast") ?: return emptyList()
            (0 until c.length()).mapNotNull { i ->
                val o = c.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
                val nome = o.optString("name").trim().ifEmpty { return@mapNotNull null }
                val papel = o.optString("character").trim().ifEmpty { o.optJSONArray("roles")?.optJSONObject(0)?.optString("character")?.trim().orEmpty() }
                Pessoa(id, nome, papel.take(60), ElencoTmdb.foto(o.optString("profile_path")))
            }.distinctBy { it.id }.take(ElencoTmdb.MAX_ELENCO)
        }.getOrDefault(emptyList())

        private fun letraLatina(c: Char) = c.isLetter() && Character.UnicodeScript.of(c.code) == Character.UnicodeScript.LATIN

        fun lerNomeLatino(json: String): String? = runCatching {
            val a = JSONObject(json).optJSONArray("also_known_as") ?: return null
            (0 until a.length()).map { a.optString(it).trim() }
                .firstOrNull { n -> n.length in 2..60 && n.any(::letraLatina) && n.filter { it.isLetter() }.all(::letraLatina) }
        }.getOrNull()

        fun lerCreditosCompletos(json: String): Creditos? = runCatching {
            val c = JSONObject(json).optJSONArray("cast") ?: return null
            val ids = HashSet<Pair<Boolean, Int>>()
            val nomes = HashSet<String>()
            for (i in 0 until c.length()) {
                val o = c.optJSONObject(i) ?: continue
                val serie = when (o.optString("media_type")) { "tv" -> true; "movie" -> false; else -> continue }
                o.optInt("id").takeIf { it > 0 }?.let { ids += serie to it }
                val ano = o.optString(if (serie) "first_air_date" else "release_date").take(4).toIntOrNull() ?: continue
                for (campo in if (serie) listOf("name", "original_name") else listOf("title", "original_title"))
                    o.optString(campo).takeIf { it.isNotBlank() }?.let { nomes += ElencoTmdb.chaveNome(serie, it, ano) }
            }
            Creditos(ids, nomes).takeIf { ids.isNotEmpty() || nomes.isNotEmpty() }
        }.getOrNull()

        fun lerProvedores(json: String, pais: String): List<String> = runCatching {
            val p = JSONObject(json).optJSONObject("results")?.optJSONObject(pais) ?: return emptyList()
            val todos = ArrayList<Pair<Int, String>>()
            for (tipo in listOf("flatrate", "free", "ads")) {
                val a = p.optJSONArray(tipo) ?: continue
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { o ->
                    o.optString("provider_name").trim().takeIf { it.isNotEmpty() }?.let { todos += o.optInt("display_priority", 999) to OndeAssistir.limparNome(it) }
                }
            }
            todos.sortedBy { it.first }.map { it.second }.distinct().take(OndeAssistir.MAX_PROVEDORES)
        }.getOrDefault(emptyList())

        fun lerBusca(json: String): List<Achado> = runCatching {
            val r = JSONObject(json).optJSONArray("results") ?: return emptyList()
            (0 until r.length()).mapNotNull { i ->
                val o = r.optJSONObject(i) ?: return@mapNotNull null
                val serie = when (o.optString("media_type")) { "tv" -> true; "movie" -> false; else -> return@mapNotNull null }
                val id = o.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
                val nome = o.optString(if (serie) "name" else "title").trim().ifEmpty { return@mapNotNull null }
                val ano = o.optString(if (serie) "first_air_date" else "release_date").take(4).toIntOrNull()
                Achado(serie, id, nome, ano)
            }
        }.getOrDefault(emptyList())
    }

    // ---------------------------------------------------------------- respostas inteiras

    @Test fun respostasDeExemplo() {
        assertEquals("Piloto", ElencoTmdb.lerEpisodio(recurso("tv-episode.json"))!!.first)
        val filme = ElencoTmdb.lerElenco(recurso("movie-credits.json"))
        assertEquals(listOf(1190668, 933238, 1640, 1782, 100), filme.map { it.id })    // repetido, sem id e sem nome saem
        assertEquals("https://image.tmdb.org/t/p/w185/BE2sdjpgsa2rNTFa66f7upkaOP.jpg", filme[0].foto)
        assertEquals("", filme[3].foto)   // caminho fora do padrão
        val serie = ElencoTmdb.lerElenco(recurso("tv-aggregate-credits.json"))
        assertEquals(listOf("Walter White", "Jesse Pinkman", "", ""), serie.map { it.personagem })
        assertEquals("Chang Chen", ElencoTmdb.lerNomeLatino(recurso("person.json")))
        val c = ElencoTmdb.lerCreditosCompletos(recurso("person-combined-credits.json"))!!
        assertEquals(setOf(false to 693134, false to 438631, true to 61811, false to 787699), c.ids)
        assertEquals(7, c.nomes.size)   // título e original de 3 títulos com ano, e o "Sem id" (o nome vale sem id)
        assertEquals(listOf("Prime Video", "Netflix", "Max"), OndeAssistir.lerProvedores(recurso("movie-providers.json"), "BR").take(3))
        assertEquals(listOf(Achado(false, 438631, "Duna", 2021), Achado(true, 90228, "Duna: A Profecia", 2024), Achado(false, 841, "Duna", null)),
            OndeAssistir.lerBusca(recurso("search-multi.json")))
        for (n in listOf("tv-episode.json", "movie-credits.json", "tv-aggregate-credits.json", "person.json", "person-combined-credits.json",
                "movie-providers.json", "search-multi.json")) mesmaSaida(n, recurso(n))
    }

    private fun mesmaSaida(caso: String, json: String) {
        assertEquals(caso, Antigo.lerEpisodio(json), ElencoTmdb.lerEpisodio(json))
        assertEquals(caso, Antigo.lerElenco(json), ElencoTmdb.lerElenco(json))
        assertEquals(caso, Antigo.lerNomeLatino(json), ElencoTmdb.lerNomeLatino(json))
        assertEquals(caso, Antigo.lerCreditosCompletos(json), ElencoTmdb.lerCreditosCompletos(json))
        for (p in listOf("BR", "US", "PT")) assertEquals("$caso $p", Antigo.lerProvedores(json, p), OndeAssistir.lerProvedores(json, p))
        assertEquals(caso, Antigo.lerBusca(json), OndeAssistir.lerBusca(json))
    }

    // ---------------------------------------------------------------- cada campo torto

    /** Valores do tipo errado; "sumir" apaga o campo. */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", " 77 ", "true", "tv", "movie", "person", "2024-01-02",
        "Chang Chen", "Netflix", 7, 0, -1, 2.9, 1e3, true, false, JSONObject().put("a", 1), JSONObject().put("character", "Z"),
        JSONArray().put(1).put("b"), JSONArray().put(JSONObject().put("character", "Y")), JSONArray(), JSONObject(), "sumir")

    /** Campos de texto: o null deles é a diferença de propósito (fica fora daqui, no teste dela). */
    private val textos = setOf("name", "title", "original_title", "original_name", "release_date", "first_air_date", "overview",
        "character", "profile_path", "media_type", "provider_name", "also_known_as[*]", "also_known_as[2]")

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
        for (c in caminhos) {
            val texto = c.substringAfterLast('.') in textos
            // Item de lista de textos "sumido" vira null no lugar (para o índice não mudar): também é o null de texto.
            val itemDeTexto = texto && c.endsWith("]")
            for (v in tortos.filter { !(itemDeTexto && it == "sumir") } + if (texto) emptyList() else listOf(JSONObject.NULL)) {
                val o = JSONObject(json); trocar(o, partes(c), v)
                yield("$c=$v" to o.toString())
            }
        }
    }

    @Test fun tortosDaoAMesmaSaida() {
        val porArquivo = mapOf(
            "tv-episode.json" to listOf("name", "overview"),
            "movie-credits.json" to listOf("cast", "cast[0]", "cast[*].id", "cast[0].id", "cast[*].name", "cast[1].name", "cast[*].character",
                "cast[0].character", "cast[*].profile_path", "cast[0].profile_path", "cast[0].roles"),
            "tv-aggregate-credits.json" to listOf("cast", "cast[*].roles", "cast[0].roles", "cast[*].roles[0]", "cast[0].roles[0]",
                "cast[*].roles[0].character", "cast[1].roles[*]", "cast[*].id", "cast[2].name"),
            "person.json" to listOf("also_known_as", "also_known_as[*]", "also_known_as[2]", "name"),
            "person-combined-credits.json" to listOf("cast", "cast[0]", "cast[*].media_type", "cast[0].media_type", "cast[2].media_type",
                "cast[*].id", "cast[0].id", "cast[*].release_date", "cast[0].release_date", "cast[2].first_air_date", "cast[*].title",
                "cast[0].original_title", "cast[2].name", "cast[2].original_name"),
            "movie-providers.json" to listOf("results", "results.BR", "results.*", "results.BR.flatrate", "results.BR.flatrate[0]",
                "results.BR.flatrate[*].provider_name", "results.BR.flatrate[0].provider_name", "results.BR.flatrate[*].display_priority",
                "results.BR.flatrate[1].display_priority", "results.BR.free", "results.BR.free[0].display_priority", "results.BR.ads",
                "results.BR.ads[0]", "results.BR.rent"),
            "search-multi.json" to listOf("results", "results[0]", "results[*].media_type", "results[1].media_type", "results[*].id",
                "results[0].id", "results[*].title", "results[1].name", "results[0].release_date", "results[1].first_air_date"),
        )
        var n = 0
        for ((arq, caminhos) in porArquivo) for ((caso, json) in variantes(recurso(arq), caminhos)) { mesmaSaida("$arq $caso", json); n++ }
        assertTrue(n > 1500)
        for (t in listOf("", "{", "[]", "[1]", "null", "7", "\"x\"", "{}", """{"cast":{}}""", """{"results":"x"}""", """{"results":[]}""",
                """{"also_known_as":"Chang Chen"}""", """{"cast":[7,null,"x"]}""")) mesmaSaida(t, t)
    }

    @Test fun nullDeTextoViraVazioDePropósito() {
        // Antes (org.json do Android): o texto "null" virava personagem, "outro nome" latino, nome de serviço e chave de título.
        assertEquals(listOf(Pessoa(1, "Ana", "Rainha", "")),
            ElencoTmdb.lerElenco("""{"cast":[{"id":1,"name":"Ana","character":null,"roles":[{"character":"Rainha"}],"profile_path":null}]}"""))
        assertEquals("Chang Chen", ElencoTmdb.lerNomeLatino("""{"also_known_as":[null,"Chang Chen"]}"""))
        assertNull(ElencoTmdb.lerEpisodio("""{"name":"Piloto","overview":null}"""))
        assertEquals(emptyList<String>(), OndeAssistir.lerProvedores("""{"results":{"BR":{"flatrate":[{"provider_name":null}]}}}""", "BR"))
        assertEquals(Creditos(setOf(false to 3), emptySet()),
            ElencoTmdb.lerCreditosCompletos("""{"cast":[{"id":3,"media_type":"movie","title":null,"original_title":null,"release_date":"2020-01-01"}]}"""))
    }
}
