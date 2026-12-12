package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.InfoExterna
import br.paulo.tvlauncher.player.SincronizarFilmes
import br.paulo.tvlauncher.player.SincronizarFilmes.EntradaSimkl
import br.paulo.tvlauncher.player.SincronizarFilmes.Ep
import br.paulo.tvlauncher.player.SincronizarFilmes.Ids
import br.paulo.tvlauncher.player.SincronizarFilmes.Item
import br.paulo.tvlauncher.player.SincronizarFilmes.ListaFora
import br.paulo.tvlauncher.player.SincronizarFilmes.Pausa
import br.paulo.tvlauncher.player.SincronizarFilmes.Tipo
import br.paulo.tvlauncher.player.SincronizarFilmes.Visto
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada da sincronização com Trakt, Simkl e MDBList (SyncModels, refatoração G, 02/12/2026): a mesma saída do
 * leitor antigo (JSONObject campo a campo, copiado aqui como [Antigo]) nas respostas de exemplo de resources/sync (no
 * formato das documentações, valores inventados) e nelas com cada campo usado trocado por um tipo errado, apagado ou
 * null. Diferença de propósito, testada à parte: null num campo de texto conta como ausente, e type explícito
 * diferente de "movie"/"show" em traktLerItens é rejeitado em vez de cair no fallback por presença de movie/show.
 */
class SyncJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/sync/$n")!!.readText()

    /** O leitor de antes (SincronizarFilmes.kt até 02/12/2026), sem mudar uma linha. */
    private object Antigo {
        private fun inteiro(o: JSONObject, k: String): Int? = when (val v = o.opt(k)) {
            is Number -> v.toInt().takeIf { it > 0 }
            is String -> v.trim().toIntOrNull()?.takeIf { it > 0 }
            else -> null
        }

        fun lerIds(o: JSONObject?): Ids {
            if (o == null) return Ids()
            val imdb = o.optString("imdb").trim().takeIf { InfoExterna.idImdbValido(it) }
            return Ids(inteiro(o, "tmdb"), imdb, inteiro(o, "trakt"), inteiro(o, "simkl") ?: inteiro(o, "simkl_id"))
        }

        fun lerItem(o: JSONObject?, tipo: Tipo): Item? {
            if (o == null) return null
            val ids = lerIds(o.optJSONObject("ids"))
            if (ids.vazio) return null
            return Item(tipo, ids, o.optString("title").takeIf { it != "null" }.orEmpty(), inteiro(o, "year"))
        }

        fun lerData(s: String?): Long? = s?.takeIf { it.isNotBlank() && it != "null" }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

        private fun arranjo(json: String): JSONArray? = runCatching { JSONArray(json) }.getOrNull()

        fun traktLerItens(json: String): List<Item>? {
            // Corpo ilegível (ou cortado no limite de 2 MB) = null, nunca "lista vazia": vazia apagaria os Interesses daqui.
            val a = arranjo(json) ?: return null
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                when (o.optString("type").trim()) {
                    "movie" -> lerItem(o.optJSONObject("movie"), Tipo.FILME)
                    "show" -> lerItem(o.optJSONObject("show"), Tipo.SERIE)
                    "" -> o.optJSONObject("movie")?.let { lerItem(it, Tipo.FILME) } ?: o.optJSONObject("show")?.let { lerItem(it, Tipo.SERIE) }
                    else -> null
                }
            }
        }

        fun traktLerVistos(json: String, tipo: Tipo): List<Visto>? {
            val a = arranjo(json) ?: return null
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val item = lerItem(o.optJSONObject(if (tipo == Tipo.FILME) "movie" else "show"), tipo) ?: return@mapNotNull null
                val reset = lerData(o.optString("reset_at"))
                val eps = HashSet<Ep>()
                o.optJSONArray("seasons")?.let { ts ->
                    for (j in 0 until ts.length()) {
                        val t = ts.optJSONObject(j) ?: continue
                        val n = t.optInt("number", -1).takeIf { it >= 0 } ?: continue
                        val es = t.optJSONArray("episodes") ?: continue
                        for (k in 0 until es.length()) {
                            val e = es.optJSONObject(k) ?: continue
                            // Reassistindo (reset_at): o que foi visto antes do recomeço não conta.
                            if (reset != null && (lerData(e.optString("last_watched_at")) ?: Long.MAX_VALUE) < reset) continue
                            e.optInt("number", -1).takeIf { it >= 0 }?.let { eps += Ep(n, it) }
                        }
                    }
                }
                Visto(item, lerData(o.optString("last_watched_at")) ?: 0, eps)
            }
        }

        fun traktLerPausas(json: String): List<Pausa> {
            val a = arranjo(json) ?: return emptyList()
            return (0 until a.length()).mapNotNull { i -> lerPausa(a.optJSONObject(i)) }
        }

        fun lerPausa(o: JSONObject?): Pausa? {
            if (o == null) return null
            val prog = o.optDouble("progress", -1.0).toFloat().takeIf { it in 0f..100f } ?: return null
            val quando = lerData(o.optString("paused_at")) ?: 0
            val id = o.optLong("id", 0)
            val ep = o.optJSONObject("episode")
            return if (ep != null || o.optString("type") == "episode") {
                val s = lerItem(o.optJSONObject("show"), Tipo.SERIE) ?: return null
                val t = ep?.optInt("season", -1) ?: -1; val n = ep?.optInt("number", -1) ?: -1
                if (t < 0 || n < 0) return null
                Pausa(s, Ep(t, n), prog, quando, id)
            } else {
                Pausa(lerItem(o.optJSONObject("movie"), Tipo.FILME) ?: return null, null, prog, quando, id)
            }
        }

        fun traktLerAtividades(json: String): Map<String, String> = runCatching {
            val o = JSONObject(json)
            val m = HashMap<String, String>()
            fun pega(grupo: String, campo: String) { o.optJSONObject(grupo)?.optString(campo)?.takeIf { it.isNotBlank() && it != "null" }?.let { m["$grupo.$campo"] = it } }
            pega("movies", "watched_at"); pega("movies", "paused_at"); pega("episodes", "watched_at"); pega("episodes", "paused_at")
            pega("watchlist", "updated_at"); pega("movies", "watchlisted_at"); pega("shows", "watchlisted_at"); pega("lists", "updated_at")
            o.optString("all").takeIf { it.isNotBlank() && it != "null" }?.let { m["all"] = it }
            m
        }.getOrDefault(emptyMap())

        fun traktLerListas(json: String): List<ListaFora> {
            val a = arranjo(json) ?: return emptyList()
            return (0 until a.length()).mapNotNull { i -> lerListaTrakt(a.optJSONObject(i), "") }
        }

        fun traktLerCurtidas(json: String): List<ListaFora> {
            val a = arranjo(json) ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val l = a.optJSONObject(i)?.optJSONObject("list") ?: return@mapNotNull null
                val dono = l.optJSONObject("user")?.optJSONObject("ids")?.optString("slug").orEmpty()
                lerListaTrakt(l, dono)
            }
        }

        private fun lerListaTrakt(o: JSONObject?, dono: String): ListaFora? {
            if (o == null) return null
            val id = o.optJSONObject("ids")?.let { inteiro(it, "trakt") } ?: return null
            val nome = o.optString("name").trim().takeIf { it.isNotEmpty() } ?: return null
            return ListaFora("trakt", id.toString(), nome.take(80), o.optInt("item_count", 0), dono)
        }

        fun simklLerTodos(json: String): List<EntradaSimkl>? = runCatching {
            val o = JSONObject(json)
            val r = ArrayList<EntradaSimkl>()
            for ((grupo, campo, tipo) in listOf(Triple("movies", "movie", Tipo.FILME), Triple("shows", "show", Tipo.SERIE), Triple("anime", "show", Tipo.SERIE))) {
                val a = o.optJSONArray(grupo) ?: continue
                for (i in 0 until a.length()) {
                    val e = a.optJSONObject(i) ?: continue
                    val item = lerItem(e.optJSONObject(campo), tipo) ?: continue
                    r += EntradaSimkl(item, e.optString("status"), lerData(e.optString("last_watched_at")) ?: lerData(e.optString("added_to_watchlist_at")) ?: 0)
                }
            }
            r as List<EntradaSimkl>
        }.getOrNull()   // ilegível ou cortado: null (a sincronização pula; lista vazia apagaria tudo)

        fun simklLerAtividades(json: String): Map<String, String> = runCatching {
            val o = JSONObject(json)
            val m = HashMap<String, String>()
            o.optString("all").takeIf { it.isNotBlank() && it != "null" }?.let { m["all"] = it }
            for (g in listOf("movies", "tv_shows", "anime")) {
                val x = o.optJSONObject(g) ?: continue
                for (c in listOf("plantowatch", "completed", "watching", "playback", "removed_from_list")) {
                    x.optString(c).takeIf { it.isNotBlank() && it != "null" }?.let { m["$g.$c"] = it }
                }
            }
            m
        }.getOrDefault(emptyMap())

        fun simklLerIds(json: String): Set<Int>? = runCatching {
            val o = JSONObject(json)
            val r = HashSet<Int>()
            for ((grupo, campo) in listOf("movies" to "movie", "shows" to "show", "anime" to "show")) {
                val a = o.optJSONArray(grupo) ?: continue
                for (i in 0 until a.length()) {
                    val e = a.optJSONObject(i) ?: continue
                    val ids = (e.optJSONObject(campo) ?: e).optJSONObject("ids") ?: continue
                    inteiro(ids, "simkl")?.let { r += it }
                }
            }
            r as Set<Int>
        }.getOrNull()

        fun mdblistLerListas(json: String): List<ListaFora> {
            val a = arranjo(json) ?: runCatching { JSONObject(json).optJSONArray("lists") }.getOrNull() ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val id = inteiro(o, "id") ?: return@mapNotNull null
                val nome = o.optString("name").trim().takeIf { it.isNotEmpty() && it != "null" } ?: return@mapNotNull null
                ListaFora("mdblist", id.toString(), nome.take(80), o.optInt("items", 0), o.optString("user_name").takeIf { it != "null" }.orEmpty())
            }
        }

        fun mdblistLerItens(json: String): List<Item> = runCatching {
            val o = JSONObject(json)
            val r = ArrayList<Pair<Int, Item>>()
            for ((g, tipo) in listOf("movies" to Tipo.FILME, "shows" to Tipo.SERIE)) {
                val a = o.optJSONArray(g) ?: continue
                for (i in 0 until a.length()) {
                    val e = a.optJSONObject(i) ?: continue
                    val ids = lerIds(e.optJSONObject("ids")).let { if (it.imdb == null) it.copy(imdb = e.optString("imdb_id").takeIf { s -> InfoExterna.idImdbValido(s) }) else it }
                    if (ids.vazio) continue
                    r += e.optInt("rank", Int.MAX_VALUE) to Item(tipo, ids, e.optString("title").takeIf { it != "null" }.orEmpty(), inteiro(e, "release_year"))
                }
            }
            r.sortedBy { it.first }.map { it.second }
        }.getOrDefault(emptyList())
    }

    private val f = SincronizarFilmes

    private fun mesmaSaida(caso: String, json: String) {
        assertEquals(caso, Antigo.traktLerItens(json), f.traktLerItens(json))
        for (t in Tipo.values()) assertEquals("$caso $t", Antigo.traktLerVistos(json, t), f.traktLerVistos(json, t))
        assertEquals(caso, Antigo.traktLerPausas(json), f.traktLerPausas(json))
        assertEquals(caso, Antigo.traktLerAtividades(json), f.traktLerAtividades(json))
        assertEquals(caso, Antigo.traktLerListas(json), f.traktLerListas(json))
        assertEquals(caso, Antigo.traktLerCurtidas(json), f.traktLerCurtidas(json))
        assertEquals(caso, Antigo.simklLerTodos(json), f.simklLerTodos(json))
        assertEquals(caso, Antigo.simklLerAtividades(json), f.simklLerAtividades(json))
        assertEquals(caso, Antigo.simklLerIds(json), f.simklLerIds(json))
        assertEquals(caso, Antigo.mdblistLerListas(json), f.mdblistLerListas(json))
        assertEquals(caso, Antigo.mdblistLerItens(json), f.mdblistLerItens(json))
    }

    private val arquivos = listOf("trakt-watchlist.json", "trakt-watched-movies.json", "trakt-watched-shows.json", "trakt-playback.json",
        "trakt-activities.json", "trakt-lists.json", "trakt-likes.json", "simkl-all-items.json", "simkl-ids.json", "simkl-activities.json",
        "mdblist-lists.json", "mdblist-liked.json", "mdblist-items.json")

    @Test fun respostasDeExemplo() {
        val w = f.traktLerItens(recurso("trakt-watchlist.json"))!!
        assertEquals(3, w.size); assertEquals(Item(Tipo.FILME, Ids(155, null, 120), "The Dark Knight", 2008), w[2])   // ids e ano em texto
        assertEquals(setOf(Ep(1, 1), Ep(1, 3), Ep(2, 1)), f.traktLerVistos(recurso("trakt-watched-shows.json"), Tipo.SERIE)!![0].eps)   // o 1x2 foi antes do reset_at; o 1x3 sem data conta
        val p = f.traktLerPausas(recurso("trakt-playback.json"))
        assertEquals(3, p.size); assertEquals(4_000_000_001L, p[2].id); assertEquals(Ep(2, 5), p[2].ep)
        assertEquals(9, f.traktLerAtividades(recurso("trakt-activities.json")).size)
        assertEquals(listOf("55", "77"), f.traktLerListas(recurso("trakt-lists.json")).map { it.id })
        assertEquals(listOf("exemplo", ""), f.traktLerCurtidas(recurso("trakt-likes.json")).map { it.dono })
        assertEquals(4, f.simklLerTodos(recurso("simkl-all-items.json"))!!.size)
        assertEquals(setOf(53536, 7, 967226, 38636), f.simklLerIds(recurso("simkl-ids.json")))
        assertEquals("2025-11-01T10:00:00Z", f.simklLerAtividades(recurso("simkl-activities.json"))["anime.removed_from_list"])
        assertEquals(listOf("2194", "31"), f.mdblistLerListas(recurso("mdblist-lists.json")).map { it.id })
        assertEquals(2, f.mdblistLerListas(recurso("mdblist-liked.json")).size)
        assertEquals(listOf(278, 238, 1396), f.mdblistLerItens(recurso("mdblist-items.json")).map { it.ids.tmdb })
        for (n in arquivos) mesmaSaida(n, recurso(n))
    }

    /** Valores do tipo errado; "sumir" apaga o campo (num item de lista, põe null). */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", " 77 ", "12.7", "true", "FALSE", "null", "tt0111161", "tt12",
        "movie", "show", "episode", "2014-10-11T17:00:54.000Z", "2014-09-30T00:00:00Z", 7, 0, -1, 2.9, 1e3, 150.5, 1_487_889_741L, true, false,
        JSONObject().put("tmdb", 5), JSONObject().put("name", "x"), JSONArray().put(1).put("b"), JSONArray().put(JSONObject().put("number", 4)),
        JSONArray(), JSONObject(), "sumir")

    /** Inteiro fora do Int: só onde o leitor antigo também dava a volta (ids, anos) ou lia Long/Double. */
    private val grandes = setOf("tmdb", "trakt", "simkl", "simkl_id", "year", "release_year", "id", "progress")

    /** Campos de texto em que null é a diferença de propósito (fora da troca por null). */
    private val textos = setOf("title", "imdb", "type", "paused_at", "last_watched_at", "reset_at", "status", "added_to_watchlist_at", "name",
        "slug", "user_name", "imdb_id", "all", "watched_at", "updated_at", "watchlisted_at", "plantowatch", "completed", "watching", "playback",
        "removed_from_list")

    private fun trocar(raiz: Any, caminho: List<String>, v: Any) {
        val passo = caminho.first(); val resto = caminho.drop(1)
        when (raiz) {
            is JSONObject -> {
                if (passo == "*") { for (k in raiz.keys().asSequence().toList()) trocar(raiz, listOf(k) + resto, v); return }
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

    private fun partes(c: String) = c.replace("[", ".").replace("]", "").split('.').filter { it.isNotEmpty() }

    @Test fun tortosDaoAMesmaSaida() {
        val item = listOf("movie", "show", "movie.ids", "show.ids", "movie.title", "show.title", "movie.year", "show.year", "movie.ids.tmdb",
            "movie.ids.imdb", "movie.ids.trakt", "show.ids.tmdb", "show.ids.simkl", "show.ids.simkl_id", "type")
        fun cada(vararg c: String) = listOf("[*]", "[0]") + (item + c).flatMap { listOf("[*].$it", "[0].$it") }
        val caminhos = mapOf(
            "trakt-watchlist.json" to cada(),
            "trakt-watched-movies.json" to cada("last_watched_at"),
            "trakt-watched-shows.json" to cada("last_watched_at", "reset_at", "seasons", "seasons[*]", "seasons[0].number", "seasons[*].episodes",
                "seasons[0].episodes[*]", "seasons[*].episodes[*].number", "seasons[0].episodes[1].last_watched_at", "seasons[*].episodes[*].last_watched_at"),
            "trakt-playback.json" to cada("progress", "paused_at", "id", "episode", "episode.season", "episode.number"),
            "trakt-activities.json" to listOf("all", "movies", "episodes", "shows", "watchlist", "lists", "*", "movies.watched_at", "movies.paused_at",
                "movies.watchlisted_at", "episodes.watched_at", "episodes.paused_at", "shows.watchlisted_at", "watchlist.updated_at", "lists.updated_at"),
            "trakt-lists.json" to listOf("[*]", "[0]", "[*].name", "[0].name", "[*].item_count", "[0].item_count", "[*].ids", "[0].ids", "[*].ids.trakt", "[3].ids.trakt"),
            "trakt-likes.json" to listOf("[*]", "[0].list", "[*].list.name", "[0].list.ids", "[0].list.ids.trakt", "[*].list.item_count", "[0].list.user",
                "[0].list.user.ids", "[*].list.user.ids.slug"),
            "simkl-all-items.json" to listOf("movies", "shows", "anime", "*", "movies[*]", "movies[0].movie", "movies[*].status", "movies[0].last_watched_at",
                "movies[*].last_watched_at", "movies[0].added_to_watchlist_at", "movies[*].movie.ids.tmdb", "movies[0].movie.ids.simkl", "shows[0].show",
                "shows[0].show.ids", "anime[0].show.ids.simkl", "anime[*].status", "movies[1].movie.year"),
            "simkl-ids.json" to listOf("movies", "*", "movies[*]", "movies[0].movie", "movies[1].ids", "movies[1].ids.simkl", "movies[0].movie.ids",
                "movies[0].movie.ids.simkl", "shows[0].show.ids.simkl", "anime[*].show", "anime[1].show.ids"),
            "simkl-activities.json" to listOf("all", "movies", "tv_shows", "anime", "*", "movies.plantowatch", "movies.completed", "movies.playback",
                "movies.removed_from_list", "tv_shows.watching", "tv_shows.removed_from_list", "anime.watching", "anime.removed_from_list"),
            "mdblist-lists.json" to listOf("[*]", "[0]", "[*].id", "[0].id", "[1].id", "[*].name", "[0].name", "[*].items", "[1].items", "[0].user_name"),
            "mdblist-liked.json" to listOf("lists", "lists[*]", "lists[0].id", "lists[*].name", "lists[0].items", "lists[0].user_name"),
            "mdblist-items.json" to listOf("movies", "shows", "*", "movies[*]", "movies[0].rank", "movies[*].rank", "movies[1].imdb_id", "movies[*].ids",
                "movies[1].ids.tmdb", "movies[0].ids.imdb", "movies[*].title", "movies[0].release_year", "shows[0].release_year", "shows[0].ids"))
        var n = 0
        for ((arq, cs) in caminhos) for (c in cs) {
            val p = partes(c)
            val ehTexto = p.last() in textos
            val extra = (if (ehTexto) emptyList() else listOf<Any>(JSONObject.NULL)) + if (p.last() in grandes) listOf<Any>(4_294_967_297L) else emptyList()
            for (v in tortos + extra) {
                val o: Any = recurso(arq).trim().let { if (it.startsWith("[")) JSONArray(it) else JSONObject(it) }
                trocar(o, p, v)
                mesmaSaida("$arq $c=$v", o.toString()); n++
            }
        }
        assertTrue("só $n variações", n > 5000)
        for (t in listOf("", "{", "[", "[]", "[1]", "null", "7", "\"x\"", "{}", "[{}]", "[null,{\"type\":\"movie\"}]", """{"movies":[]}""",
                """{"movies":{}}""", """{"lists":[1,{}]}""", """[{"plays":1""", """{"movies":[{"movie":{"ids":{"simkl":1}}}],"anime":7}"""))
            mesmaSaida(t, t)
    }

    @Test fun nullDeTextoContaComoAusenteDePropósito() {
        // Antes (org.json do Android): o status "null" entrava na biblioteca, a lista se chamava "null" e o dono era "null".
        assertEquals("", f.simklLerTodos("""{"movies":[{"status":null,"movie":{"ids":{"simkl":1}}}]}""")!!.single().status)
        assertTrue(f.traktLerListas("""[{"name":null,"ids":{"trakt":5}}]""").isEmpty())
        assertEquals("", f.traktLerCurtidas("""[{"list":{"name":"L","ids":{"trakt":5},"user":{"ids":{"slug":null}}}}]""").single().dono)
        assertNull(f.traktLerItens("""[{"type":"movie","movie":{"ids":{"imdb":null}}}]""")!!.singleOrNull())
    }
}
